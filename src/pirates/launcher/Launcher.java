package pirates.launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 해적 서버 런처 — 켜면 업데이트를 맞추고 게임을 띄워 서버에 바로 들어간다. */
public final class Launcher {
    public static final String VERSION = "1.5.1";

    static final Color BG = new Color(0x10, 0x18, 0x24);
    static final Color PANEL = new Color(0x1a, 0x26, 0x36);
    static final Color GOLD = new Color(0xe8, 0xb9, 0x4a);
    static final Color TEXT = new Color(0xe6, 0xea, 0xf0);
    static final Color DIM = new Color(0x8a, 0x96, 0xa8);

    final Path root;
    final Game game;
    final Map<String, Object> settings;
    final Path settingsFile;
    final String packUrl;

    JFrame frame;
    JTextField nameField;
    Ui.Seg memSeg;
    JCheckBox autoJoin;
    JProgressBar bar;
    JLabel status, packLabel;
    Ui.GoldButton play;
    Ui.Stage stage;
    Ui.Drawer drawer;
    Ui.IconButton gearBtn;
    javax.swing.Timer anim;
    long startNanos = System.nanoTime();
    volatile Pack lastPack;

    Launcher(Path root) throws IOException {
        this.root = root;
        this.game = new Game(root);
        this.settingsFile = root.resolve("settings.json");
        this.settings = Files.isRegularFile(settingsFile)
                ? Json.obj(Json.parse(Files.readString(settingsFile))) : new LinkedHashMap<>();
        String url = Json.str(settings.get("packUrl"));
        this.packUrl = url != null && !url.isBlank() ? url : bakedPackUrl();
    }

    static String bakedPackUrl() {
        try (InputStream in = Launcher.class.getResourceAsStream("/pack-url.txt")) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {}
        return "http://127.0.0.1:8099/manifest.json";
    }

    static Path dataDir() {
        String override = System.getProperty("pirates.home");
        if (override != null) return Path.of(override);
        String appdata = System.getenv("APPDATA");
        return appdata != null ? Path.of(appdata, "PiratesLauncher") : Path.of(System.getProperty("user.home"), ".pirates-launcher");
    }

    public static void main(String[] args) throws Exception {
        Path root = dataDir();
        Files.createDirectories(root);
        Log.open(root.resolve("launcher.log"));
        Log.i("런처 " + VERSION + " · 자바 " + System.getProperty("java.version") + " · 폴더 " + root);
        Launcher l = new Launcher(root);
        if (args.length > 0 && args[0].equals("--headless")) { l.headless(args); return; }
        // --resume: 업데이트로 스스로 바뀐 뒤 다시 켜진 것 — 묻지 않고 바로 게임을 이어서 켠다
        boolean resume = args.length > 0 && args[0].equals("--resume");
        SwingUtilities.invokeLater(() -> { l.show(); if (resume) l.start(); });
    }

    // ───────────── 트레이(게임 중에도 런처가 남아 업데이트를 지켜본다) ─────────────

    TrayIcon tray;
    String watchedPack, notifiedPack;
    long lastPoll;

    void trayOn() {
        if (!SystemTray.isSupported() || tray != null) return;
        try {
            Image img;
            try (InputStream in = Launcher.class.getResourceAsStream("/icon.png")) { img = in != null ? javax.imageio.ImageIO.read(in) : new java.awt.image.BufferedImage(16, 16, 2); }
            PopupMenu menu = new PopupMenu();
            MenuItem openItem = new MenuItem("런처 열기");
            openItem.addActionListener(e -> SwingUtilities.invokeLater(() -> { frame.setVisible(true); frame.setState(Frame.NORMAL); frame.toFront(); }));
            MenuItem quitItem = new MenuItem("런처 끄기 (게임은 그대로)");
            quitItem.addActionListener(e -> System.exit(0));
            menu.add(openItem);
            menu.add(quitItem);
            tray = new TrayIcon(img, "해적 서버 런처 — 게임 실행 중", menu);
            tray.setImageAutoSize(true);
            tray.addActionListener(e -> SwingUtilities.invokeLater(() -> { frame.setVisible(true); frame.toFront(); }));
            SystemTray.getSystemTray().add(tray);
        } catch (Exception e) { Log.w("트레이를 못 만듦: " + e.getMessage()); tray = null; }
    }

    void trayOff() {
        if (tray != null) { try { SystemTray.getSystemTray().remove(tray); } catch (Exception ignored) {} tray = null; }
    }

    void notifyTray(String title, String msg) {
        Log.i(title + " — " + msg);
        if (tray != null) tray.displayMessage(title, msg, TrayIcon.MessageType.INFO);
    }

    /** 지금 게임 폴더에 깔린 상태(경로 → sha1) — 게임을 켤 때 묶음으로 채우고, 게임 중에 바로 바꾼 실시간 리소스를 더한다 */
    final Map<String, String> installed = new java.util.concurrent.ConcurrentHashMap<>();
    volatile Thread liveThread;
    volatile String handledPack;

    Path stagedDir() { return root.resolve("cache").resolve("staged"); }

    /**
     * 게임 중 1분마다 목록을 본다. 새 묶음이 올라왔으면 따로 일꾼을 띄워
     *  - 실시간 리소스(pirates-live/ — 그림 · 소리 · 모델 · 번역)는 게임 폴더에 바로 받고 신호를 써서 게임 안에서 다시 읽게 하고(재시작 없음)
     *  - 나머지(모드 등)는 cache/staged 에 미리 받아 둔다 — 서버가 업데이트로 내보내면 받는 시간 없이 바로 다시 켠다.
     */
    void pollWhilePlaying() {
        long now = System.currentTimeMillis();
        if (now - lastPoll < Long.getLong("pirates.pollSeconds", 60) * 1000) return;
        lastPoll = now;
        if (liveThread != null && liveThread.isAlive()) return;
        try {
            Pack pk = Pack.fetch(packUrl, root.resolve("cache").resolve("manifest-peek.json"));
            String v = pk.version() + "/" + Json.str(pk.launcher().get("version"));
            if (watchedPack == null || v.equals(watchedPack) || v.equals(handledPack)) return;
            handledPack = v;
            liveThread = new Thread(() -> applyWhilePlaying(pk), "live-update");
            liveThread.setDaemon(true);
            liveThread.start();
        } catch (Exception ignored) {}
    }

    void applyWhilePlaying(Pack pk) {
        try {
            Net.Progress quiet = (d, t, w) -> {};
            Pack.Plan plan = pk.plan(game.gameDir, stagedDir(), installed);
            int liveCount = plan.live().size() + plan.liveRemoved().size();
            if (liveCount > 0) {
                Net.downloadAll(plan.live(), "실시간 리소스", quiet);
                for (Path p : plan.liveRemoved()) Files.deleteIfExists(p);
                installed.putAll(plan.liveSha());
                for (Path p : plan.liveRemoved()) installed.remove(game.gameDir.relativize(p).toString().replace('\\', '/'));
                Files.writeString(game.gameDir.resolve("pirates-live.signal"), pk.version());   // 게임 속 pirates_live 모드가 보고 다시 읽는다
                notifyTray("업데이트 적용됨", "새 그림 · 소리 " + liveCount + "개를 게임을 끄지 않고 적용했습니다.");
            }
            if (!plan.pre().isEmpty()) {
                Files.createDirectories(stagedDir());
                Net.downloadAll(plan.pre(), "미리 받기", quiet);
                notifyTray("업데이트 준비됨", "새 파일 " + plan.pre().size() + "개를 미리 받아 두었습니다. 서버가 적용하면 바로 다시 접속합니다.");
            }
            Log.i("게임 중 업데이트: 실시간 " + liveCount + "개 · 미리 받기 " + plan.pre().size() + "개 (" + pk.version() + ")");
        } catch (Exception e) {
            Log.w("게임 중 업데이트 실패 — 다음에 켤 때 받습니다: " + e.getMessage());
            handledPack = null;                                   // 다음 확인 때 다시 시도
        }
    }

    // ───────────── 화면 ─────────────

    static final int W = 1180, H = 720;
    static final String SITE = "https://pirates.notangry.fun";
    final java.util.List<Component> hideOnDrawer = new java.util.ArrayList<>();

    void browse(String url) { try { Desktop.getDesktop().browse(URI.create(url)); } catch (Exception e) { Log.e("주소 열기 실패: " + url, e); } }

    void show() {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
        Ui.loadFonts();
        frame = new JFrame("해적 서버 런처");
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setUndecorated(true);
        try (InputStream in = Launcher.class.getResourceAsStream("/icon.png")) {
            if (in != null) frame.setIconImage(javax.imageio.ImageIO.read(in));
        } catch (IOException ignored) {}

        stage = new Ui.Stage();
        stage.setPreferredSize(new Dimension(W, H));

        // 윗줄(홈페이지와 같은 크림색 머리): 메뉴는 홈페이지 해당 쪽을 연다 · 끌어서 옮기기 · 작게 · 닫기
        int nx = 296;
        for (String[] m : new String[][]{{"공지 사항", "/notice"}, {"뉴스", "/news"}, {"랭킹", "/ranking"}, {"해적단", "/crews"}, {"제보&문의", "/report"}}) {
            Ui.NavLink nl = new Ui.NavLink(m[0], () -> browse(SITE + m[1]));
            int w = nl.prefWidth() + 16;
            nl.setBounds(nx, 0, w, Ui.HEADER);
            stage.add(nl); hideOnDrawer.add(nl);
            nx += w + 6;
        }
        Ui.Pill site = new Ui.Pill("공식 홈페이지", () -> browse(SITE + "/main"));
        site.setBounds(W - 92 - 16 - 150, (Ui.HEADER - 44) / 2, 150, 44);
        stage.add(site); hideOnDrawer.add(site);
        Ui.IconButton min = new Ui.IconButton("min", () -> frame.setState(Frame.ICONIFIED));
        Ui.IconButton close = new Ui.IconButton("close", () -> System.exit(0));
        min.glyph = Ui.INK; close.glyph = Ui.INK;
        min.setBounds(W - 92, 0, 46, Ui.HEADER - 1);
        close.setBounds(W - 46, 0, 46, Ui.HEADER - 1);
        stage.add(min); stage.add(close);
        java.awt.event.MouseAdapter drag = new java.awt.event.MouseAdapter() {
            Point from;
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                if (drawer.open.target > 0 && e.getX() < drawer.getX()) { toggleDrawer(); return; }   // 서랍 바깥을 누르면 닫음
                from = e.getPoint();
            }
            @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                if (from == null || from.y > Ui.HEADER) return;
                Point p = frame.getLocation();
                frame.setLocation(p.x + e.getX() - from.x, p.y + e.getY() - from.y);
            }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) { from = null; }
        };
        stage.addMouseListener(drag);
        stage.addMouseMotionListener(drag);

        Ui.Pill allNews = new Ui.Pill("전체 보기", () -> browse(SITE + "/notice"));
        allNews.setBounds(Ui.NEWS.x + Ui.NEWS.width - 24 - 116, Ui.NEWS.y + 16, 116, 40);
        stage.add(allNews); hideOnDrawer.add(allNews);

        // 오른쪽 아래 「출항」 패널: 닉네임 · 시작 · 설정 · 진행
        int px = Ui.PLAY.x + 24, py = Ui.PLAY.y + 24, pw = Ui.PLAY.width - 48;
        nameField = new Ui.NameField(Json.str(settings.getOrDefault("name", "")), "닉네임 (영문 · 숫자 · _ 3~16자)");
        nameField.setBounds(px, py, pw, 48);
        stage.add(nameField);
        play = new Ui.GoldButton("게임 시작");
        play.setBounds(px - 8, py + 58, pw - 76 + 8, 84);
        play.addActionListener(e -> start());
        stage.add(play);
        Ui.IconButton gear = gearBtn = new Ui.IconButton("gear", this::toggleDrawer);
        gear.setBounds(px + pw - 76, py + 62, 76, 76);
        gear.setToolTipText("설정");
        stage.add(gear);
        status = Ui.label("준비됨", Ui.f(Ui.krSemi, 13f), Ui.TEXT);
        status.setBounds(px + 2, py + 150, pw, 20);
        stage.add(status);
        bar = new Ui.Line();
        bar.setBounds(px, py + 176, pw, 6);
        stage.add(bar);
        packLabel = Ui.label("업데이트 확인 전", Ui.f(Ui.kr, 12f), Ui.FAINT);
        packLabel.setBounds(px + 2, py + 190, pw, 18);
        stage.add(packLabel);

        // 설정 서랍
        drawer = new Ui.Drawer();
        int dw = 380;
        drawer.setBounds(W, 0, dw, H);
        Object mem = settings.get("memoryGB");
        memSeg = new Ui.Seg(new int[]{4, 6, 8, 10, 12}, (int) (mem == null ? 6 : Json.num(mem, 6)));
        memSeg.setBounds(32, 124, dw - 64, 44);
        drawer.add(memSeg);
        JLabel memHint = Ui.label("PC 메모리의 절반 이하를 권합니다", Ui.f(Ui.kr, 12f), Ui.FAINT);
        memHint.setBounds(34, 174, dw - 64, 18);
        drawer.add(memHint);
        autoJoin = new Ui.Toggle("켜지면 서버에 바로 들어가기", Json.bool(settings.get("autoJoin"), true));
        autoJoin.setBounds(30, 234, dw - 60, 34);
        drawer.add(autoJoin);
        JButton gameDir = Ui.textButton("게임 폴더 열기", () -> open(game.gameDir));
        gameDir.setBounds(32, 314, (dw - 64 - 10) / 2, 40);
        drawer.add(gameDir);
        JButton logs = Ui.textButton("기록 폴더 열기", () -> open(root));
        logs.setBounds(32 + (dw - 64 - 10) / 2 + 10, 314, (dw - 64 - 10) / 2, 40);
        drawer.add(logs);
        JLabel ver = Ui.label("런처 " + VERSION, Ui.f(Ui.kr, 12f), Ui.FAINT);
        ver.setBounds(34, H - 52, dw - 64, 18);
        drawer.add(ver);
        Ui.IconButton dClose = new Ui.IconButton("close", this::toggleDrawer);
        dClose.setBounds(dw - 62, 34, 40, 40);
        drawer.add(dClose);
        hideOnDrawer.addAll(java.util.List.of(nameField, play, gear, status, bar, packLabel));
        stage.add(drawer);
        stage.setComponentZOrder(drawer, 0);

        frame.setContentPane(stage);
        frame.getRootPane().setDefaultButton(play);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        anim = new javax.swing.Timer(33, e -> tickAnim());
        anim.start();
        peekManifest();
        new Thread(this::serverLoop, "server-status").start();
    }

    void toggleDrawer() {
        drawer.open.target = drawer.open.target > 0 ? 0 : 1;
        drawer.setVisible(true);
    }

    /** 30fps: 배경 흐름 · 단추 빛 · 서랍 밀기 · 진행 막대 반짝임. 창이 안 보이면 쉰다 */
    void tickAnim() {
        if (!frame.isShowing() || frame.getState() == Frame.ICONIFIED) return;
        double t = (System.nanoTime() - startNanos) / 1e9;
        stage.t = t; play.t = t; ((Ui.Line) bar).t = t;
        stage.intro.step(0.08);
        play.hover.step(0.25); play.press.step(0.4);
        if (drawer.open.step(0.22) || drawer.isVisible()) {
            int dw = drawer.getWidth();
            double e = 1 - Math.pow(1 - drawer.open.v, 3);
            drawer.setLocation((int) Math.round(W - dw * e), 0);
            if (drawer.open.v == 0 && drawer.open.target == 0) drawer.setVisible(false);
            stage.dim = drawer.open.v;
            boolean hide = drawer.open.v > 0.01;             // 서랍 뒤 단추는 감춘다(무대는 직접 어둡게 그린다)
            for (Component c : hideOnDrawer) if (c.isVisible() == hide) c.setVisible(!hide);
        }
        for (Component c : stage.getComponents()) {
            if (c instanceof Ui.IconButton ib) ib.hover.step(0.3);
            if (c instanceof Ui.NavLink nl && nl.hover.step(0.3)) nl.repaint();
            if (c instanceof Ui.Pill pl) pl.hover.step(0.3);
        }
        for (Component c : drawer.getComponents()) if (c instanceof Ui.Pill pl) pl.hover.step(0.3);
        for (Component c : drawer.getComponents()) if (c instanceof Ui.IconButton ib) ib.hover.step(0.3);
        if (autoJoin instanceof Ui.Toggle tg) tg.a.step(0.3);
        stage.repaint();
    }

    /** 20초마다 서버 목록 핑으로 열림 · 접속자 수를 본다(창이 보일 때만) */
    void serverLoop() {
        while (true) {
            try {
                if (frame.isShowing()) {
                    Pack pk = lastPack;
                    String hp = pk != null ? serverOf(pk) : null;
                    if (hp != null && !hp.isBlank()) {
                        String host = hp; int port = 25565;
                        int c = hp.lastIndexOf(':');
                        if (c > 0) { host = hp.substring(0, c); port = Integer.parseInt(hp.substring(c + 1)); }
                        String json = GameWatch.statusJson(host, port);
                        String text; int state;
                        if (json == null) { text = "서버 닫힘 · 점검 중일 수 있어요"; state = 2; }
                        else {
                            long on = num(json, "online"), max = num(json, "max");
                            text = on >= 0 ? "서버 열림 · " + on + (max > 0 ? " / " + max : "") + "명 접속 중" : "서버 열림";
                            state = 1;
                        }
                        SwingUtilities.invokeLater(() -> { stage.serverText = text; stage.serverState = state; });
                    }
                }
                Thread.sleep(lastPack == null ? 2000 : 20_000);
            } catch (InterruptedException e) { return; }
            catch (Exception e) { try { Thread.sleep(20_000); } catch (InterruptedException ie) { return; } }
        }
    }

    static long num(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Long.parseLong(m.group(1)) : -1;
    }

    /** 배너 글: 목록의 hero {kicker, title, red, sub} — 빈 칸은 기본 글 */
    static Ui.Hero heroOf(Pack pk) {
        Map<String, Object> h = Json.obj(pk.m.get("hero"));
        Ui.Hero d = Ui.Hero.DEFAULT;
        java.util.function.BiFunction<String, String, String> v = (k, def) -> { String s = Json.str(h.get(k)); return s == null || s.isBlank() ? def : s; };
        return new Ui.Hero(v.apply("kicker", d.kicker()), v.apply("title", d.title()), v.apply("red", d.red()), v.apply("sub", d.sub()));
    }

    /** 첫 화면 소식 카드: 목록의 news, 없으면 공지 · 묶음 판으로 만든다 */
    static List<Ui.Card> cardsOf(Pack pk) {
        List<Ui.Card> out = new java.util.ArrayList<>();
        for (Object o : pk.news()) {
            Map<String, Object> n = Json.obj(o);
            String title = Json.str(n.get("title"));
            if (title == null) continue;
            out.add(new Ui.Card(Json.str(n.get("tag")), title, Json.str(n.get("body")), Json.str(n.get("date"))));
        }
        if (out.isEmpty()) {
            if (!pk.notice().isBlank()) out.add(new Ui.Card("공지", "공지", pk.notice(), ""));
            String v = pk.version();
            String date = v != null && v.length() >= 10 ? v.substring(0, 10).replace('-', '.') : "";
            out.add(new Ui.Card("업데이트", "최신 업데이트 묶음", "판 " + v + " — 게임 시작을 누르면 바뀐 파일만 받아 바로 들어갑니다.", date));
            out.add(new Ui.Card("안내", "게임 중에도 업데이트", "업데이트가 올라오면 런처가 알아서 받고 다시 접속합니다. 런처를 끄지 마세요.", ""));
            out.add(new Ui.Card("홈페이지", "공식 홈페이지", "공지 · 랭킹 · 해적단 소식은 윗줄 메뉴나 「전체 보기」 로 바로 볼 수 있습니다.", ""));
        }
        return out;
    }

    void open(Path p) {
        try { Files.createDirectories(p); Desktop.getDesktop().open(p.toFile()); } catch (Exception e) { Log.e("폴더 열기 실패", e); }
    }

    /** 켜자마자 목록만 읽어 판 · 공지 · 런처 새 판을 보여 준다 */
    void peekManifest() {
        new Thread(() -> {
            try {
                Pack pk = Pack.fetch(packUrl, root.resolve("cache").resolve("manifest.json"));
                lastPack = pk;
                SwingUtilities.invokeLater(() -> {
                    packLabel.setText(pk.name() + " · 묶음 " + pk.version() + " · 런처 " + VERSION);
                    stage.cards = cardsOf(pk);
                    stage.hero = heroOf(pk);
                    if (Json.obj(settings).get("memoryGB") == null) memSeg.set(pk.memDefault());
                    checkLauncherUpdate(pk);
                });
            } catch (Exception e) {
                Log.w("업데이트 서버에 닿지 않음: " + e.getMessage());
                SwingUtilities.invokeLater(() -> {
                    packLabel.setText("업데이트 서버에 닿지 않음 — 시작을 누르면 다시 시도합니다");
                    stage.cards = List.of(new Ui.Card("안내", "업데이트 서버에 닿지 않음", "인터넷 연결을 확인해 주세요. 게임 시작을 누르면 다시 시도합니다.", ""));
                });
            }
        }, "peek").start();
    }

    void checkLauncherUpdate(Pack pk) {
        // 새 판이 스스로 바꿀 수 있게 올라와 있으면 묻지 않고 받아서 바꾼 뒤 다시 켠다
        if (SelfUpdate.available(pk) && play.isEnabled()) {
            play.setEnabled(false);
            status.setText("새 런처 " + Json.str(pk.launcher().get("version")) + " 로 바꾸는 중… 잠시 뒤 다시 켜집니다");
            new Thread(() -> {
                boolean ok = SelfUpdate.apply(pk, root, new String[0], (d, t, w) -> {});
                if (ok) { try { Thread.sleep(800); } catch (InterruptedException ignored) {} System.exit(0); }
                SwingUtilities.invokeLater(() -> { play.setEnabled(true); status.setText("런처를 바꾸지 못했습니다 — 지금 판으로 계속합니다"); askLauncherUpdate(pk); });
            }, "self-update").start();
            return;
        }
        askLauncherUpdate(pk);
    }

    /** 스스로 못 바꾸는 판(런타임까지 바뀜 · 쓰기 못 하는 폴더)은 받는 곳을 연다 */
    void askLauncherUpdate(Pack pk) {
        String newest = Json.str(pk.launcher().get("version"));
        String url = Json.str(pk.launcher().get("url"));
        if (newest == null || compare(newest, VERSION) <= 0) return;
        int r = JOptionPane.showConfirmDialog(frame,
                "새 런처 " + newest + " 이(가) 나왔습니다(지금 " + VERSION + ").\n받는 곳을 열까요?",
                "런처 업데이트", JOptionPane.YES_NO_OPTION);
        if (r == JOptionPane.YES_OPTION && url != null) {
            try { Desktop.getDesktop().browse(URI.create(url)); } catch (Exception e) { Log.e("주소 열기 실패", e); }
        }
    }

    static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int k = 0; k < Math.max(x.length, y.length); k++) {
            int p = k < x.length ? parse(x[k]) : 0, q = k < y.length ? parse(y[k]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int parse(String s) { try { return Integer.parseInt(s.replaceAll("\\D", "")); } catch (Exception e) { return 0; } }

    void setStatus(String s, long done, long total) {
        SwingUtilities.invokeLater(() -> {
            status.setText(s);
            play.sub = !play.isEnabled() && total > 0 ? (done * 100 / total) + "%" : "";
            if (s.startsWith("게임 실행 중")) play.setText("게임 실행 중");
            if (total > 0) { bar.setIndeterminate(false); bar.setMaximum(1000); bar.setValue((int) (done * 1000 / total)); }
            else bar.setIndeterminate(true);
        });
    }

    static String mb(long b) { return String.format("%.1f MB", b / 1048576.0); }

    void start() {
        String name = nameField.getText().trim();
        if (!name.matches("[A-Za-z0-9_]{3,16}")) {
            JOptionPane.showMessageDialog(frame, "닉네임은 영문 · 숫자 · _ 로 3~16자입니다.", "닉네임", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int mem = memSeg.get();
        settings.put("name", name);
        settings.put("memoryGB", (long) mem);
        settings.put("autoJoin", autoJoin.isSelected());
        saveSettings();
        play.setEnabled(false);
        new Thread(() -> runAll(name, mem, autoJoin.isSelected()), "launch").start();
    }

    void saveSettings() {
        try { Files.writeString(settingsFile, Json.write(settings)); } catch (IOException e) { Log.e("설정 저장 실패", e); }
    }

    void runAll(String name, int mem, boolean join) {
        try {
            Net.Progress pr = (d, t, what) -> setStatus(what + (t > 0 ? "  " + mb(d) + " / " + mb(t) : ""), d, t);
            Process proc;
            while (true) {
                proc = prepareAndLaunch(name, mem, join, pr);
                setStatus("게임 실행 중 — 런처는 트레이에서 업데이트를 지켜봅니다", 1, 1);
                SwingUtilities.invokeLater(() -> { trayOn(); if (tray != null) frame.setVisible(false); else frame.setState(Frame.ICONIFIED); });
                boolean updateKick = GameWatch.waitForExitOrUpdateKick(proc, game.gameDir.resolve("logs").resolve("latest.log"),
                        System.currentTimeMillis(), this::pollWhilePlaying);
                if (!updateKick) break;
                // 서버가 업데이트를 적용하며 내보냈다 → 런처까지 새 판이면 스스로 바꿔 이어서 켜고, 아니면 파일만 맞춰 다시 켠다
                SwingUtilities.invokeLater(() -> { frame.setVisible(true); frame.setState(Frame.NORMAL); });
                notifyTray("업데이트 적용 중", "새 파일을 받고 게임을 다시 켭니다. 그대로 기다려 주세요.");
                try {
                    Pack pk = Pack.fetch(packUrl, root.resolve("cache").resolve("manifest.json"));
                    if (SelfUpdate.available(pk) && SelfUpdate.apply(pk, root, new String[]{"--resume"}, pr)) {
                        trayOff();
                        System.exit(0);
                    }
                    if (join) GameWatch.waitServer(serverOf(pk), 180_000, pr);
                } catch (IOException e) { Log.w("업데이트 확인 실패 — 받아 둔 목록으로 다시 켭니다: " + e.getMessage()); }
            }
            int code = proc.exitValue();
            Log.i("게임 끝남(코드 " + code + ")");
            SwingUtilities.invokeLater(() -> {
                trayOff();
                frame.setVisible(true);
                frame.setState(Frame.NORMAL);
                play.setEnabled(true);
                bar.setIndeterminate(false); bar.setValue(0);
                if (code != 0) {
                    status.setText("게임이 오류로 끝났습니다(코드 " + code + ")");
                    int r = JOptionPane.showConfirmDialog(frame, "게임이 오류로 끝났습니다. 기록 폴더를 열까요?\n(game-output.log · game\\logs\\latest.log)",
                            "오류", JOptionPane.YES_NO_OPTION, JOptionPane.ERROR_MESSAGE);
                    if (r == JOptionPane.YES_OPTION) open(root);
                } else status.setText("준비됨");
            });
        } catch (Throwable e) {
            Log.e("실행 실패", e);
            SwingUtilities.invokeLater(() -> {
                play.setEnabled(true);
                bar.setIndeterminate(false); bar.setValue(0);
                status.setText("실패: " + e.getMessage());
                JOptionPane.showMessageDialog(frame, "실패했습니다:\n" + e.getMessage() + "\n\n기록: " + Log.file(), "오류", JOptionPane.ERROR_MESSAGE);
            });
        }
    }

    /** 업데이트 맞추기 → 바닐라 · NeoForge 설치 → 게임 실행 */
    Process prepareAndLaunch(String name, int mem, boolean join, Net.Progress pr) throws IOException {
        Path cache = root.resolve("cache").resolve("manifest.json");
        Pack pk;
        try {
            pr.update(0, 0, "업데이트 확인 중");
            pk = Pack.fetch(packUrl, cache);
        } catch (IOException e) {
            Log.w("업데이트 서버에 닿지 않음: " + e.getMessage());
            pk = Pack.cached(cache, packUrl);
            if (pk == null) throw new IOException("업데이트 서버에 닿지 않고, 받아 둔 파일도 없습니다 (" + e.getMessage() + ")");
            if (!askOffline()) throw new IOException("취소함");
        }
        Log.i("묶음 " + pk.version() + " · MC " + pk.mc() + " · NeoForge " + pk.neoforge());
        watchedPack = pk.version() + "/" + Json.str(pk.launcher().get("version"));
        game.installVanilla(pk.mc(), pr);
        game.installNeoForge(pk.mc(), pk.neoforge(), pr);
        Thread lt = liveThread;                                   // 게임 중 미리 받던 중이면 끝날 때까지 기다린다(같은 파일을 두 번 받지 않게)
        if (lt != null && lt.isAlive()) {
            pr.update(0, 0, "미리 받던 업데이트 마무리 중");
            try { lt.join(5 * 60_000); } catch (InterruptedException ignored) {}
        }
        pk.sync(game.gameDir, stagedDir(), pr);
        installed.clear();
        installed.putAll(pk.shaMap());
        handledPack = null;
        pr.update(0, 0, "게임 켜는 중");
        return game.launch(pk.mc(), pk.neoforge(), name, mem, join ? serverOf(pk) : null);
    }

    /** 접속 주소 — 시험용으로 -Dpirates.server=주소:포트 를 주면 그걸 쓴다 */
    static String serverOf(Pack pk) { return System.getProperty("pirates.server", pk.server()); }

    boolean askOffline() {
        if (frame == null) return true;
        final int[] r = new int[1];
        try {
            SwingUtilities.invokeAndWait(() -> r[0] = JOptionPane.showConfirmDialog(frame,
                    "업데이트 서버에 닿지 않습니다.\n지난번에 받은 파일로 켤까요? (서버와 판이 다르면 못 들어갈 수 있습니다)",
                    "업데이트 확인 실패", JOptionPane.YES_NO_OPTION));
        } catch (Exception e) { return false; }
        return r[0] == JOptionPane.YES_OPTION;
    }

    /** 시험용: --headless <닉네임> [메모리GB] [nojoin] — 화면 없이 같은 길을 밟는다 */
    void headless(String[] a) throws Exception {
        String name = a.length > 1 ? a[1] : "PirateQA";
        int mem = a.length > 2 ? Integer.parseInt(a[2]) : 6;
        boolean join = !(a.length > 3 && a[3].equals("nojoin"));
        final long[] last = {0};
        Net.Progress pr = (d, t, what) -> {
            long now = System.currentTimeMillis();
            if (now - last[0] > 3000) { last[0] = now; Log.i("… " + what + (t > 0 ? " " + mb(d) + " / " + mb(t) : "")); }
        };
        // 시험: 목록에 새 런처가 있으면 스스로 바꾸고 같은 인자로 다시 켠다
        Pack peek = Pack.fetch(packUrl, root.resolve("cache").resolve("manifest.json"));
        if (SelfUpdate.available(peek) && SelfUpdate.apply(peek, root, a, pr)) { Log.i("새 런처로 바꾼 뒤 다시 켭니다"); System.exit(0); }
        Process p = prepareAndLaunch(name, mem, join, pr);
        Log.i("게임 프로세스 PID " + p.pid());
        // 시험: watch 를 주면 화면 모드처럼 업데이트 표식으로 내보내질 때까지 지켜보고 다시 켠다
        if (List.of(a).contains("watch")) {
            while (GameWatch.waitForExitOrUpdateKick(p, game.gameDir.resolve("logs").resolve("latest.log"), System.currentTimeMillis(), this::pollWhilePlaying)) {
                Pack pk = Pack.fetch(packUrl, root.resolve("cache").resolve("manifest.json"));
                if (SelfUpdate.available(pk) && SelfUpdate.apply(pk, root, a, pr)) { Log.i("새 런처로 바꾼 뒤 다시 켭니다"); System.exit(0); }
                if (join) GameWatch.waitServer(serverOf(pk), 180_000, pr);
                p = prepareAndLaunch(name, mem, join, pr);
                Log.i("업데이트로 게임을 다시 켬 — PID " + p.pid());
            }
            Log.i("게임 끝남(코드 " + p.exitValue() + ")");
            return;
        }
        if (a.length > 4 && a[4].equals("wait")) Log.i("게임 끝남(코드 " + p.waitFor() + ")");
    }
}
