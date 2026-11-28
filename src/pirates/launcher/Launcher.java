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
    public static final String VERSION = "1.2.0";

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
    JComboBox<String> memBox;
    JCheckBox autoJoin;
    JProgressBar bar;
    JLabel status, packLabel;
    JButton play;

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

    /** 게임 중 1분마다 목록을 보고, 새 묶음 · 새 런처가 올라오면 한 번 알린다 */
    void pollWhilePlaying() {
        long now = System.currentTimeMillis();
        if (now - lastPoll < 60_000) return;
        lastPoll = now;
        try {
            Pack pk = Pack.fetch(packUrl, root.resolve("cache").resolve("manifest-peek.json"));
            String v = pk.version() + "/" + Json.str(pk.launcher().get("version"));
            if (watchedPack != null && !v.equals(watchedPack) && !v.equals(notifiedPack)) {
                notifiedPack = v;
                notifyTray("업데이트 준비됨", "서버가 업데이트를 적용하면 런처가 알아서 받고 다시 접속합니다.");
            }
        } catch (Exception ignored) {}
    }

    // ───────────── 화면 ─────────────

    Font font(int style, float size) { return new Font("Malgun Gothic", style, 1).deriveFont(size); }

    JLabel label(String t, float size, Color c) {
        JLabel l = new JLabel(t);
        l.setFont(font(Font.PLAIN, size));
        l.setForeground(c);
        return l;
    }

    void show() {
        try { UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName()); } catch (Exception ignored) {}
        frame = new JFrame("해적 서버 런처");
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        try (InputStream in = Launcher.class.getResourceAsStream("/icon.png")) {
            if (in != null) frame.setIconImage(javax.imageio.ImageIO.read(in));
        } catch (IOException ignored) {}

        JPanel p = new JPanel(new GridBagLayout());
        p.setBackground(BG);
        p.setBorder(new EmptyBorder(28, 36, 24, 36));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1; g.insets = new Insets(0, 0, 6, 0);

        JLabel title = label("PIRATES", 40, GOLD);
        title.setFont(font(Font.BOLD, 40));
        g.gridy = 0; p.add(title, g);
        packLabel = label("업데이트 확인 전", 13, DIM);
        g.gridy = 1; g.insets = new Insets(0, 0, 22, 0); p.add(packLabel, g);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(PANEL);
        form.setBorder(new EmptyBorder(16, 18, 16, 18));
        GridBagConstraints f = new GridBagConstraints();
        f.insets = new Insets(4, 0, 4, 12); f.anchor = GridBagConstraints.WEST;

        f.gridx = 0; f.gridy = 0; form.add(label("닉네임", 14, TEXT), f);
        nameField = new JTextField(Json.str(settings.getOrDefault("name", "")), 16);
        nameField.setFont(font(Font.PLAIN, 15));
        f.gridx = 1; f.fill = GridBagConstraints.HORIZONTAL; f.weightx = 1; form.add(nameField, f);

        f.gridx = 0; f.gridy = 1; f.fill = GridBagConstraints.NONE; f.weightx = 0; form.add(label("메모리", 14, TEXT), f);
        memBox = new JComboBox<>(new String[]{"4GB", "6GB", "8GB", "10GB", "12GB"});
        memBox.setFont(font(Font.PLAIN, 14));
        Object mem = settings.get("memoryGB");
        memBox.setSelectedItem((mem == null ? 6 : Json.num(mem, 6)) + "GB");
        f.gridx = 1; form.add(memBox, f);

        autoJoin = new JCheckBox("켜지면 서버에 바로 들어가기", Json.bool(settings.get("autoJoin"), true));
        autoJoin.setFont(font(Font.PLAIN, 13));
        autoJoin.setForeground(TEXT);
        autoJoin.setBackground(PANEL);
        f.gridx = 0; f.gridy = 2; f.gridwidth = 2; form.add(autoJoin, f);

        g.gridy = 2; g.insets = new Insets(0, 0, 18, 0); p.add(form, g);

        status = label("준비됨", 13, TEXT);
        g.gridy = 3; g.insets = new Insets(0, 0, 6, 0); p.add(status, g);
        bar = new JProgressBar();
        bar.setForeground(GOLD);
        bar.setBackground(PANEL);
        bar.setBorderPainted(false);
        bar.setPreferredSize(new Dimension(10, 10));
        g.gridy = 4; g.insets = new Insets(0, 0, 18, 0); p.add(bar, g);

        play = new JButton("게임 시작");
        play.setFont(font(Font.BOLD, 18));
        play.setBackground(GOLD);
        play.setForeground(new Color(0x1a, 0x12, 0x02));
        play.setFocusPainted(false);
        play.setPreferredSize(new Dimension(10, 52));
        play.addActionListener(e -> start());
        g.gridy = 5; g.insets = new Insets(0, 0, 12, 0); p.add(play, g);

        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        links.setBackground(BG);
        links.add(link("게임 폴더 열기", () -> open(game.gameDir)));
        links.add(label("   ·   ", 12, DIM));
        links.add(link("기록 보기", () -> open(root)));
        links.add(label("   ·   런처 " + VERSION, 12, DIM));
        g.gridy = 6; g.insets = new Insets(0, 0, 0, 0); p.add(links, g);

        frame.setContentPane(p);
        frame.getRootPane().setDefaultButton(play);
        frame.setSize(440, 520);
        frame.setResizable(false);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        peekManifest();
    }

    JLabel link(String text, Runnable r) {
        JLabel l = label(text, 12, GOLD);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { r.run(); }
        });
        return l;
    }

    void open(Path p) {
        try { Files.createDirectories(p); Desktop.getDesktop().open(p.toFile()); } catch (Exception e) { Log.e("폴더 열기 실패", e); }
    }

    /** 켜자마자 목록만 읽어 판 · 공지 · 런처 새 판을 보여 준다 */
    void peekManifest() {
        new Thread(() -> {
            try {
                Pack pk = Pack.fetch(packUrl, root.resolve("cache").resolve("manifest.json"));
                SwingUtilities.invokeLater(() -> {
                    packLabel.setText(pk.name() + " · 묶음 " + pk.version() + (pk.notice().isEmpty() ? "" : " · " + pk.notice()));
                    if (Json.obj(settings).get("memoryGB") == null) memBox.setSelectedItem(pk.memDefault() + "GB");
                    checkLauncherUpdate(pk);
                });
            } catch (Exception e) {
                Log.w("업데이트 서버에 닿지 않음: " + e.getMessage());
                SwingUtilities.invokeLater(() -> packLabel.setText("업데이트 서버에 닿지 않음 — 시작을 누르면 다시 시도합니다"));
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
        int mem = Integer.parseInt(((String) memBox.getSelectedItem()).replace("GB", ""));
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
                    if (join) GameWatch.waitServer(pk.server(), 180_000, pr);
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
        pk.sync(game.gameDir, pr);
        pr.update(0, 0, "게임 켜는 중");
        return game.launch(pk.mc(), pk.neoforge(), name, mem, join ? pk.server() : null);
    }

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
                if (join) GameWatch.waitServer(pk.server(), 180_000, pr);
                p = prepareAndLaunch(name, mem, join, pr);
                Log.i("업데이트로 게임을 다시 켬 — PID " + p.pid());
            }
            Log.i("게임 끝남(코드 " + p.exitValue() + ")");
            return;
        }
        if (a.length > 4 && a[4].equals("wait")) Log.i("게임 끝남(코드 " + p.waitFor() + ")");
    }
}
