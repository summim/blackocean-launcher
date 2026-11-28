package pirates.launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * 런처 화면 부품 — 공식 홈페이지(pirates.notangry.fun)와 같은 모양으로 직접 그린다.
 * 크림색 윗줄(해골 문장 · PIRATES SERVER · 메뉴) · 짙은 갈색 책상 바탕 · 달밤 바다 배너(곰 · 용 해적선) · 금테 패널 · 금빛 단추.
 * 색 · 글꼴 · 그림자 값은 홈페이지 CSS 에서 그대로 옮겼다. 움직임은 타이머 하나(30fps)로 돌리고, 창이 안 보이면 멈춘다.
 */
final class Ui {
    private Ui() {}

    // ── 색 (홈페이지 CSS 값) ──
    static final Color CREAM_T = new Color(0xF3E9D2), CREAM_B = new Color(0xE8DAB9);
    static final Color INK = new Color(0x2A1C0E), BODY = new Color(0x140E0A);
    static final Color RING = new Color(0xC99A45), GOLD_TXT = new Color(0xFFE3A0), ACTIVE = new Color(0xFFE6A8);
    static final Color BTN_T = new Color(0x3A2614), BTN_B = new Color(0x1F1309);
    static final Color PANEL_TXT = new Color(0xF6EAD0), MUTED = new Color(246, 234, 208, 150), FAINT = new Color(246, 234, 208, 95);
    static final Color RED = new Color(0x8A1E14);
    static final Color GOLD = new Color(0xF2C661), GOLD_D = new Color(0xC8922E), GOLD_L = new Color(0xFFE6A3);
    static final Color GREEN = new Color(0x4ADE80), RED_L = new Color(0xF87171);
    // 옛 이름(다른 파일에서 씀)
    static final Color TEXT = PANEL_TXT, DIM = MUTED;

    // ── 글꼴 (주아체 Jua · Cinzel, 둘 다 SIL OFL — res/fonts) ──
    static Font kr, krSemi, krBold, cinzel, han;
    static void loadFonts() {
        // 한글은 전부 주아체(오너 지시 11-29). 굵기가 하나뿐이라 kr · krSemi · krBold · han 이 같은 글꼴이다
        Font jua = load("/fonts/Jua-Regular.ttf", new Font("Malgun Gothic", Font.BOLD, 14));
        kr = jua; krSemi = jua; krBold = jua; han = jua;
        cinzel = load("/fonts/Cinzel-Black.ttf", new Font("Serif", Font.BOLD, 14));
    }
    private static Font load(String res, Font fallback) {
        try (InputStream in = Ui.class.getResourceAsStream(res)) {
            if (in == null) return fallback;
            Font f = Font.createFont(Font.TRUETYPE_FONT, in);
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(f);
            return f;
        } catch (Exception e) { Log.w("글꼴 못 읽음 " + res + ": " + e.getMessage()); return fallback; }
    }
    /** 주아체에 없는 기호(· — 「」 … ›)를 비슷한 글자로 바꾼다 — 그대로 두면 네모(□)로 나온다 */
    static String t(String s) {
        if (s == null || kr == null) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (kr.canDisplay(c)) { b.append(c); continue; }
            switch (c) {
                case '·', '∙', '•', '・' -> b.append(kr.canDisplay('ㆍ') ? 'ㆍ' : '|');
                case '—', '–' -> b.append('-');
                case '「', '」', '“', '”' -> b.append('"');
                case '‘', '’' -> b.append('\'');
                case '…' -> b.append("...");
                case '›' -> b.append('>');
                default -> b.append(Character.isWhitespace(c) ? ' ' : c);
            }
        }
        return b.toString();
    }
    static Font f(Font base, float size) { return base.deriveFont(size); }
    static Font spaced(Font base, float size, float tracking) {
        return base.deriveFont(java.util.Map.of(java.awt.font.TextAttribute.SIZE, size, java.awt.font.TextAttribute.TRACKING, tracking));
    }

    static Graphics2D hq(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g;
    }

    static BufferedImage image(String res) {
        try (InputStream in = Ui.class.getResourceAsStream(res)) { return in == null ? null : javax.imageio.ImageIO.read(in); }
        catch (Exception e) { return null; }
    }

    /** 미리 줄여 둔 그림(큰 그림을 매 프레임 줄이지 않게) */
    static BufferedImage scaled(BufferedImage src, int w, int h, boolean alpha) {
        if (src == null || w <= 0 || h <= 0) return null;
        BufferedImage cur = src;
        int cw = src.getWidth(), ch = src.getHeight();
        while (cw / 2 >= w && ch / 2 >= h) {                       // 크게 줄일 때는 반씩 여러 번(계단 없이)
            cw /= 2; ch /= 2;
            BufferedImage half = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D hg = half.createGraphics();
            hg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            hg.drawImage(cur, 0, 0, cw, ch, null);
            hg.dispose();
            cur = half;
        }
        BufferedImage out = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB_PRE : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(cur, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** 0..1 로 부드럽게 따라가는 값 */
    static final class Anim {
        double v, target;
        boolean step(double speed) { double d = target - v; if (Math.abs(d) < 0.002) { boolean ch = v != target; v = target; return ch; } v += d * speed; return true; }
    }

    static Color mix(Color a, Color b, double k) {
        k = Math.max(0, Math.min(1, k));
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * k), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * k),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * k), (int) (a.getAlpha() + (b.getAlpha() - a.getAlpha()) * k));
    }
    static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a))); }

    /** 홈페이지 패널(.qpanel): 연한 크림 유리 · 금빛 안쪽 테두리 · 위쪽 밝은 선 · 아래 그림자 */
    static void panel(Graphics2D g, double x, double y, double w, double h, double r) {
        for (int i = 1; i <= 8; i++) {                    // 그림자 0 24px 44px -22px rgba(0,0,0,.9)
            g.setColor(new Color(0, 0, 0, 18));
            g.fill(new RoundRectangle2D.Double(x + 4 - i * 0.5, y + 14 + i, w - 8 + i, h - 10, r, r));
        }
        RoundRectangle2D rr = new RoundRectangle2D.Double(x, y, w, h, r, r);
        g.setColor(new Color(0x1C140D)); g.fill(rr);          // 밑바탕(책상 위에 놓인 판)
        g.setColor(new Color(255, 246, 226, 18)); g.fill(rr);  // rgba(255,246,226,.07)
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(new Color(243, 226, 190, 62));              // inset 0 0 0 1.5px rgba(243,226,190,.24)
        g.draw(new RoundRectangle2D.Double(x + .75, y + .75, w - 1.5, h - 1.5, r, r));
        g.setColor(new Color(255, 250, 235, 36));              // inset 0 1px 0 rgba(255,250,235,.14)
        Shape old = g.getClip();
        g.clip(rr);
        g.drawLine((int) (x + r / 2), (int) y + 1, (int) (x + w - r / 2), (int) y + 1);
        g.setClip(old);
        g.setStroke(new BasicStroke(1f));
    }

    /** 글을 너비에 맞춰 줄 나눔(한글은 글자 단위) — 최대 줄 수를 넘으면 … */
    static List<String> wrap(String s, FontMetrics fm, int width, int maxLines) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String para : s.split("\n")) {
            line.setLength(0);
            for (int i = 0; i < para.length(); i++) {
                char c = para.charAt(i);
                if (fm.stringWidth(line.toString() + c) > width && line.length() > 0) {
                    String l = line.toString();
                    int sp = l.lastIndexOf(' ');
                    if (sp > l.length() / 2 && c != ' ') { out.add(l.substring(0, sp)); line = new StringBuilder(l.substring(sp + 1)); }
                    else { out.add(l); line.setLength(0); }
                    if (c == ' ') continue;
                }
                line.append(c);
            }
            out.add(line.toString());
        }
        if (out.size() > maxLines) {
            List<String> cut = new ArrayList<>(out.subList(0, maxLines));
            String last = cut.get(maxLines - 1);
            while (!last.isEmpty() && fm.stringWidth(last + "…") > width) last = last.substring(0, last.length() - 1);
            cut.set(maxLines - 1, last + "…");
            return cut;
        }
        return out;
    }

    // ───────────── 소식 카드 · 배너 글 ─────────────
    record Card(String tag, String title, String body, String date) {}
    record Hero(String kicker, String title, String red, String sub) {
        static final Hero DEFAULT = new Hero("해적 서버", "끝없는 바다로,", "출항", "게임 시작을 누르면 업데이트를 맞추고 바로 접속합니다");
    }

    // ───────────── 무대(윗줄 · 바탕 · 배너 · 패널 · 카드) ─────────────
    static final int HEADER = 66;
    static final Rectangle HERO = new Rectangle(24, HEADER + 16, 1132, 338);
    static final Rectangle NEWS = new Rectangle(24, HEADER + 16 + 338 + 16, 712, 0);
    static final Rectangle PLAY = new Rectangle(24 + 712 + 16, HEADER + 16 + 338 + 16, 1132 - 712 - 16, 0);

    static final class Stage extends JPanel {
        final BufferedImage desk = image("/site/desk.jpg"), sea = image("/site/sail_bg.jpg"),
                bear = image("/site/cut_bear.png"), dragon = image("/site/cut_dragon.png"),
                logo = image("/site/logo_gold.png"), sym = image("/site/sym_ink.png");
        BufferedImage deskS, seaS, bearS, dragonS, logoS, symS, buf;
        double builtScale = -1;
        double t;
        List<Card> cards = List.of();
        Hero hero = Hero.DEFAULT;
        String serverText = "서버 상태 확인 중…";
        int serverState = 0;                     // 0 모름 · 1 열림 · 2 닫힘
        double dim;                              // 서랍이 열린 만큼 0..1
        final Anim intro = new Anim();

        Stage() { super(null); setOpaque(true); setBackground(BODY); intro.target = 1; }

        @Override public boolean isOptimizedDrawingEnabled() { return false; }

        @Override protected void paintChildren(Graphics g0) {
            super.paintChildren(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(new Color(201, 154, 69, 70));
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            g.dispose();
        }

        void build(double s) {
            builtScale = s;
            int W = getWidth(), H = getHeight();
            if (desk != null) {
                double k = Math.max((double) W / desk.getWidth(), (double) H / desk.getHeight());
                deskS = scaled(desk, (int) Math.ceil(desk.getWidth() * k * s), (int) Math.ceil(desk.getHeight() * k * s), false);
            }
            if (sea != null) {
                double k = (double) HERO.width / sea.getWidth();
                seaS = scaled(sea, (int) Math.ceil(HERO.width * s), (int) Math.ceil(sea.getHeight() * k * s), false);
            }
            int shipH = 340;
            if (bear != null) bearS = scaled(bear, (int) (bear.getWidth() * shipH / (double) bear.getHeight() * s), (int) (shipH * s), true);
            if (dragon != null) dragonS = scaled(dragon, (int) (dragon.getWidth() * shipH / (double) dragon.getHeight() * s), (int) (shipH * s), true);
            if (logo != null) logoS = scaled(logo, (int) (58 * s), (int) (58 * s), true);
            if (sym != null) symS = scaled(sym, (int) (40 * s), (int) (40 * 512 / 464.0 * s), true);
        }

        /** 미리 줄인 그림을 논리 좌표 (x, y) 에 그대로 찍는다 */
        static void blit(Graphics2D g, BufferedImage img, double x, double y, double s) {
            if (img == null) return;
            AffineTransform at = g.getTransform();
            g.translate(x, y);
            g.scale(1 / s, 1 / s);
            g.drawImage(img, 0, 0, null);
            g.setTransform(at);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D out = (Graphics2D) g0;
            double s = out.getTransform().getScaleX();
            int W = getWidth(), H = getHeight();
            if (builtScale != s) build(s);
            int bw = (int) Math.ceil(W * s), bh = (int) Math.ceil(H * s);
            if (buf == null || buf.getWidth() != bw || buf.getHeight() != bh) buf = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = hq(buf.getGraphics());
            g.scale(s, s);

            paintBody(g, W, H, s);
            paintHero(g, s);
            panel(g, NEWS.x, NEWS.y, NEWS.width, H - 24 - NEWS.y, 22);
            panel(g, PLAY.x, PLAY.y, PLAY.width, H - 24 - PLAY.y, 22);
            paintNews(g, H);
            paintHeader(g, W, s);
            if (dim > 0.005) { g.setColor(new Color(0, 0, 0, (int) (150 * dim))); g.fillRect(0, 0, W, H); }
            g.dispose();
            AffineTransform keep = out.getTransform();
            out.scale(1 / s, 1 / s);
            out.drawImage(buf, 0, 0, null);
            out.setTransform(keep);
        }

        void paintBody(Graphics2D g, int W, int H, double s) {
            if (deskS != null) blit(g, deskS, 0, 0, s); else { g.setColor(BODY); g.fillRect(0, 0, W, H); }
            g.setColor(new Color(20, 14, 10, 120));                   // 홈페이지보다 조금 어둡게(글씨가 많다)
            g.fillRect(0, 0, W, H);
            g.setPaint(new RadialGradientPaint(new Point2D.Double(W / 2.0, 0), W * 0.75f, new float[]{0f, 0.7f},
                    new Color[]{new Color(120, 80, 40, 60), new Color(0, 0, 0, 0)}));
            g.fillRect(0, 0, W, H);
        }

        void paintHeader(Graphics2D g, int W, double s) {
            g.setPaint(new GradientPaint(0, HEADER, new Color(0, 0, 0, 120), 0, HEADER + 16, new Color(0, 0, 0, 0)));
            g.fillRect(0, HEADER, W, 16);                                 // 아래 그림자 0 10px 24px -12px
            g.setPaint(new GradientPaint(0, 0, CREAM_T, 0, HEADER, CREAM_B));
            g.fillRect(0, 0, W, HEADER);
            g.setColor(new Color(150, 110, 50, 102));                     // inset 0 -1px 0 rgba(150,110,50,.4)
            g.fillRect(0, HEADER - 1, W, 1);
            blit(g, symS, 22, (HEADER - 40 * 512 / 464.0) / 2, s);
            g.setFont(spaced(cinzel, 18f, 0.08f));
            g.setColor(INK);
            g.drawString("PIRATES SERVER", 72, HEADER / 2 + 7);
        }

        void paintHero(Graphics2D g, double s) {
            Rectangle r = HERO;
            RoundRectangle2D rr = new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 18, 18);
            for (int i = 1; i <= 8; i++) { g.setColor(new Color(0, 0, 0, 16)); g.fill(new RoundRectangle2D.Double(r.x + 2, r.y + 8 + i, r.width - 4, r.height, 18, 18)); }
            Shape old = g.getClip();
            g.clip(rr);
            g.setColor(new Color(0x0D1626)); g.fill(rr);
            if (seaS != null) {
                double seaH = seaS.getHeight() / s;
                blit(g, seaS, r.x, r.y - (seaH * 0.47 - r.height * 0.52), s);   // 달이 배너 가운데쯤 오게
            }
            double pulse = (Math.sin(t * 0.9) + 1) / 2;                          // 달빛 숨쉬기
            g.setPaint(new RadialGradientPaint(new Point2D.Double(r.x + r.width * 0.5, r.y + r.height * 0.55), 260f,
                    new float[]{0f, 1f}, new Color[]{new Color(255, 200, 120, (int) (20 + 26 * pulse)), new Color(255, 200, 120, 0)}));
            g.fill(rr);
            g.setPaint(new RadialGradientPaint(new Point2D.Double(r.x + r.width * 0.5, r.y + r.height * 0.45), r.width * 0.32f,
                    new float[]{0f, 1f}, new Color[]{new Color(5, 10, 22, 120), new Color(5, 10, 22, 0)}));
            g.fill(rr);                                                          // 가운데 글씨 자리를 살짝 어둡게
            double bob1 = Math.sin(t * 1.15) * 4, bob2 = Math.sin(t * 1.15 + 1.9) * 4;   // 배 두 척이 물결에 흔들린다
            if (bearS != null) {
                double bwid = bearS.getWidth() / s;
                AffineTransform at = g.getTransform();
                g.rotate(Math.sin(t * 1.15 + 0.6) * 0.012, r.x + 64 + bwid / 2, r.y + r.height);
                blit(g, bearS, r.x + 64, r.y + r.height - 326 + bob1, s);
                g.setTransform(at);
            }
            if (dragonS != null) {
                double dwid = dragonS.getWidth() / s;
                AffineTransform at = g.getTransform();
                g.rotate(Math.sin(t * 1.15 + 2.5) * 0.012, r.x + r.width - 64 - dwid / 2, r.y + r.height);
                blit(g, dragonS, r.x + r.width - 64 - dwid, r.y + r.height - 326 + bob2, s);
                g.setTransform(at);
            }
            g.setPaint(new LinearGradientPaint(r.x, 0, r.x + r.width, 0, new float[]{0f, 0.5f, 1f},   // 아래 금빛 선
                    new Color[]{new Color(201, 154, 69, 60), new Color(255, 214, 130, 230), new Color(201, 154, 69, 60)}));
            g.fillRect(r.x, r.y + r.height - 3, r.width, 3);
            g.setClip(old);
            g.setColor(new Color(243, 226, 190, 50));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(new RoundRectangle2D.Double(r.x + .6, r.y + .6, r.width - 1.2, r.height - 1.2, 18, 18));
            g.setStroke(new BasicStroke(1f));

            float a = (float) intro.v;
            Composite oc = g.getComposite();
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            paintHeroText(g, r, (1 - a) * 14);
            paintServer(g, r.x + 18, r.y + 18);
            g.setComposite(oc);
        }

        void paintHeroText(Graphics2D g, Rectangle r, double rise) {
            int cx = r.x + r.width / 2;
            double y0 = r.y + rise;
            g.setFont(spaced(krBold, 15f, 0.12f));
            centered(g, hero.kicker(), cx, y0 + 70, new Color(246, 234, 208, 220), true);
            g.setFont(f(han, 58f));
            centered(g, hero.title(), cx, y0 + 138, Color.WHITE, true);
            g.setFont(f(han, 84f));                                        // 빨강 그러데이션 큰 글자(홈페이지 .red)
            FontMetrics fm = g.getFontMetrics();
            String red = t(hero.red());
            float tx = cx - fm.stringWidth(red) / 2f, ty = (float) (y0 + 224);
            Shape glyph = g.getFont().createGlyphVector(g.getFontRenderContext(), red).getOutline(tx, ty);
            for (int i = 6; i >= 1; i--) { g.setColor(new Color(0, 0, 0, 22)); g.translate(0, i * 0.8); g.fill(glyph); g.translate(0, -i * 0.8); }
            g.setColor(new Color(60, 6, 8, 230));
            g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(glyph);
            g.setStroke(new BasicStroke(1f));
            g.setPaint(new LinearGradientPaint(0, ty - fm.getAscent() * 0.78f, 0, ty, new float[]{0f, 0.45f, 1f},
                    new Color[]{new Color(0xFF8A7A), new Color(0xE8352C), new Color(0xA8121A)}));
            g.fill(glyph);
            g.setFont(f(krSemi, 14f));
            centered(g, hero.sub(), cx, y0 + 260, new Color(246, 234, 208, 200), true);
            blit(g, logoS, cx - 29, y0 + 272, builtScale);
        }

        static void centered(Graphics2D g, String s, double cx, double y, Color c, boolean shadow) {
            s = t(s);
            if (s == null || s.isEmpty()) return;
            FontMetrics fm = g.getFontMetrics();
            float x = (float) (cx - fm.stringWidth(s) / 2.0);
            if (shadow) { g.setColor(new Color(0, 0, 0, 150)); g.drawString(s, x + 1, (float) y + 2); }
            g.setColor(c);
            g.drawString(s, x, (float) y);
        }

        void paintServer(Graphics2D g, int x, int y) {
            g.setFont(f(krSemi, 12.5f));
            FontMetrics fm = g.getFontMetrics();
            int w = fm.stringWidth(t(serverText)) + 38, h = 28;
            RoundRectangle2D pill = new RoundRectangle2D.Double(x, y, w, h, h, h);
            g.setColor(new Color(10, 8, 6, 170)); g.fill(pill);
            g.setColor(new Color(243, 226, 190, 60)); g.draw(pill);
            Color dot = serverState == 1 ? GREEN : serverState == 2 ? RED_L : FAINT;
            double pulse = serverState == 1 ? (Math.sin(t * 3) + 1) / 2 : 0;
            g.setColor(alpha(dot, (int) (60 * pulse)));
            g.fill(new Ellipse2D.Double(x + 8 - 4 * pulse, y + 9 - 4 * pulse, 10 + 8 * pulse, 10 + 8 * pulse));
            g.setColor(dot);
            g.fill(new Ellipse2D.Double(x + 10, y + 11, 7, 7));
            g.setColor(PANEL_TXT);
            g.drawString(t(serverText), x + 26, y + 19);
        }

        void paintNews(Graphics2D g, int H) {
            int x = NEWS.x + 26, y = NEWS.y + 22;
            g.setFont(f(krBold, 21f));
            g.setColor(PANEL_TXT);
            g.drawString("소식", x, y + 20);
            int tw = g.getFontMetrics().stringWidth("소식");
            g.setFont(f(kr, 12f));
            g.setColor(MUTED);
            g.drawString("바다에서 들려온 이야기", x + tw + 10, y + 19);
            if (cards.isEmpty()) return;
            int n = Math.min(cards.size(), 3), gap = 12;
            int cw = (NEWS.width - 52 - gap * (n - 1)) / n;
            int cy = y + 40, ch = H - 24 - 22 - cy;
            for (int i = 0; i < n; i++) {
                Card c = cards.get(i);
                int cx = x + i * (cw + gap);
                RoundRectangle2D r = new RoundRectangle2D.Double(cx, cy, cw, ch, 16, 16);
                g.setColor(new Color(0, 0, 0, 70)); g.fill(r);
                g.setColor(new Color(243, 226, 190, 34)); g.draw(new RoundRectangle2D.Double(cx + .5, cy + .5, cw - 1, ch - 1, 16, 16));
                String tag = c.tag() == null || c.tag().isBlank() ? "공지" : t(c.tag());
                Color tc = tag.contains("업데이트") ? ACTIVE : tag.contains("이벤트") ? new Color(0x8FD3FF) : tag.contains("점검") ? RED_L : new Color(0xE9D5A8);
                g.setFont(f(krBold, 11f));
                FontMetrics tf = g.getFontMetrics();
                int tagW = tf.stringWidth(tag) + 16;
                RoundRectangle2D chip = new RoundRectangle2D.Double(cx + 14, cy + 14, tagW, 20, 20, 20);
                g.setColor(alpha(tc, 34)); g.fill(chip);
                g.setColor(alpha(tc, 150)); g.draw(chip);
                g.setColor(tc);
                g.drawString(tag, cx + 22, cy + 28);
                if (c.date() != null && !c.date().isBlank()) {
                    g.setFont(f(kr, 11f));
                    g.setColor(FAINT);
                    String d = t(c.date());
                    g.drawString(d, cx + cw - 14 - g.getFontMetrics().stringWidth(d), cy + 28);
                }
                g.setFont(f(krBold, 14.5f));
                g.setColor(PANEL_TXT);
                FontMetrics hf = g.getFontMetrics();
                g.drawString(wrap(t(c.title()), hf, cw - 28, 1).get(0), cx + 14, cy + 58);
                g.setFont(f(kr, 12f));
                g.setColor(MUTED);
                FontMetrics bf = g.getFontMetrics();
                int ly = cy + 80;
                for (String l : wrap(c.body() == null ? "" : t(c.body()), bf, cw - 28, 3)) { g.drawString(l, cx + 14, ly); ly += 18; }
            }
        }
    }

    // ───────────── 윗줄 메뉴 글자 ─────────────
    static final class NavLink extends JComponent {
        final String text; final Anim hover = new Anim();
        NavLink(String text, Runnable r) {
            this.text = text;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover.target = 1; }
                @Override public void mouseExited(MouseEvent e) { hover.target = 0; }
                @Override public void mouseClicked(MouseEvent e) { r.run(); }
            });
        }
        int prefWidth() { return getFontMetrics(f(krBold, 14f)).stringWidth(text) + 4; }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            g.setFont(f(krBold, 14f));
            FontMetrics fm = g.getFontMetrics();
            int tw = fm.stringWidth(text), x = (getWidth() - tw) / 2, y = getHeight() / 2 + fm.getAscent() / 2 - 2;
            g.setColor(mix(INK, RED, hover.v));
            g.drawString(text, x, y);
            if (hover.v > 0.01) {
                g.setColor(alpha(RING, (int) (230 * hover.v)));
                double w = tw * hover.v;
                g.fill(new RoundRectangle2D.Double(x + (tw - w) / 2, y + 7, w, 2, 2, 2));
            }
            g.dispose();
        }
    }

    // ───────────── 아이콘 단추(— · ✕ · 톱니) ─────────────
    static final class IconButton extends JButton {
        final String kind; final Anim hover = new Anim();
        Color glyph = PANEL_TXT;
        IconButton(String kind, Runnable r) {
            this.kind = kind;
            setContentAreaFilled(false); setBorderPainted(false); setFocusPainted(false); setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> r.run());
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover.target = 1; }
                @Override public void mouseExited(MouseEvent e) { hover.target = 0; }
            });
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            float hv = (float) hover.v;
            if (kind.equals("gear")) {
                darkPill(g, 4, 4, w - 8, h - 8, 18, hv, true);
                gear(g, w / 2.0, h / 2.0, 12, hv * Math.PI / 6, GOLD_TXT);
            } else {
                if (hv > 0) {
                    g.setColor(kind.equals("close") ? new Color(196, 43, 28, (int) (235 * hv)) : alpha(glyph, (int) (30 * hv)));
                    g.fillRect(0, 0, w, h);
                }
                g.setColor(kind.equals("close") && hv > 0.5 ? Color.WHITE : glyph);
                g.setStroke(new BasicStroke(1.3f));
                double cx = w / 2.0, cy = h / 2.0;
                if (kind.equals("close")) { g.draw(new Line2D.Double(cx - 5, cy - 5, cx + 5, cy + 5)); g.draw(new Line2D.Double(cx + 5, cy - 5, cx - 5, cy + 5)); }
                else g.draw(new Line2D.Double(cx - 5, cy, cx + 5, cy));
            }
            g.dispose();
        }
        static void gear(Graphics2D g, double cx, double cy, double r, double rot, Color c) {
            Path2D p = new Path2D.Double();
            int teeth = 8;
            for (int i = 0; i < teeth * 2; i++) {
                double a0 = rot + i * Math.PI / teeth, a1 = rot + (i + 1) * Math.PI / teeth;
                double rr = i % 2 == 0 ? r : r * 0.74;
                double m0 = a0 + (a1 - a0) * 0.12, m1 = a1 - (a1 - a0) * 0.12;
                if (i == 0) p.moveTo(cx + Math.cos(m0) * rr, cy + Math.sin(m0) * rr); else p.lineTo(cx + Math.cos(m0) * rr, cy + Math.sin(m0) * rr);
                p.lineTo(cx + Math.cos(m1) * rr, cy + Math.sin(m1) * rr);
            }
            p.closePath();
            Area a = new Area(p);
            a.subtract(new Area(new Ellipse2D.Double(cx - r * 0.32, cy - r * 0.32, r * 0.64, r * 0.64)));
            g.setColor(c);
            g.fill(a);
        }
    }

    /**
     * 홈페이지 기본 단추(.sub — 「참여 안내」): 짙은 갈색 그러데이션 · 금빛 안쪽 테두리 1.5px · 위쪽 밝은 선 · 아래 그림자.
     * 올라가면 테두리가 밝아지고 은은한 금빛(.qt.on 의 빛)이 번진다.
     */
    static void darkPill(Graphics2D g, double x, double y, double w, double h, double r, double hv, boolean on) {
        if (on && hv > 0.01) {
            for (int i = 1; i <= 6; i++) {
                g.setColor(new Color(255, 190, 90, (int) (13 * hv * (7 - i) / 6)));
                g.fill(new RoundRectangle2D.Double(x - i, y - i, w + i * 2, h + i * 2, r + i * 2, r + i * 2));
            }
        }
        for (int i = 1; i <= 4; i++) { g.setColor(new Color(10, 6, 2, 34)); g.fill(new RoundRectangle2D.Double(x + 2, y + 1 + i, w - 4, h, r, r)); }
        RoundRectangle2D rr = new RoundRectangle2D.Double(x, y, w, h, r, r);
        g.setPaint(new GradientPaint(0, (float) y, mix(BTN_T, new Color(0x4A3219), on ? hv * 0.6 : 0), 0, (float) (y + h), BTN_B));
        g.fill(rr);
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(on ? mix(RING, new Color(255, 214, 130), hv) : alpha(RING, 90));
        g.draw(new RoundRectangle2D.Double(x + .75, y + .75, w - 1.5, h - 1.5, r, r));
        g.setColor(new Color(255, 230, 170, on ? 90 : 40));
        Shape old = g.getClip();
        g.clip(rr);
        g.drawLine((int) (x + r / 2), (int) y + 2, (int) (x + w - r / 2), (int) y + 2);
        g.setClip(old);
        g.setStroke(new BasicStroke(1f));
    }

    // ───────────── 시작 단추 ─────────────
    static final class GoldButton extends JButton {
        final Anim hover = new Anim(), press = new Anim();
        String sub = "";
        double t;
        @Override public void setEnabled(boolean b) {
            super.setEnabled(b);
            if (b) { setText("게임 시작"); sub = ""; } else if ("게임 시작".equals(getText())) setText("준비 중");
            repaint();
        }
        GoldButton(String text) {
            super(text);
            setContentAreaFilled(false); setBorderPainted(false); setFocusPainted(false); setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover.target = 1; }
                @Override public void mouseExited(MouseEvent e) { hover.target = 0; press.target = 0; }
                @Override public void mousePressed(MouseEvent e) { press.target = 1; }
                @Override public void mouseReleased(MouseEvent e) { press.target = 0; }
            });
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            boolean on = isEnabled();
            double hv = on ? hover.v : 0, inset = on ? press.v * 1.5 : 0;
            double x = 8 + inset, y = 8 + inset, bw = w - 16 - inset * 2, bh = h - 16 - inset * 2;
            darkPill(g, x, y, bw, bh, 18, on ? Math.max(hv, 0.3) : 0, on);
            if (on) {                                                 // 금빛 반짝임이 천천히 지나간다
                Shape old = g.getClip();
                g.clip(new RoundRectangle2D.Double(x, y, bw, bh, 18, 18));
                double sx = x + ((t * 0.35) % 1.8 - 0.4) * bw;
                g.setPaint(new LinearGradientPaint((float) sx - 50, 0, (float) sx + 50, 0, new float[]{0f, 0.5f, 1f},
                        new Color[]{new Color(255, 214, 130, 0), new Color(255, 214, 130, (int) (34 + 30 * hv)), new Color(255, 214, 130, 0)}));
                g.fill(new Rectangle2D.Double(x, y, bw, bh));
                g.setClip(old);
            }
            g.setFont(f(krBold, 21f));
            FontMetrics fm = g.getFontMetrics();
            String s = getText();
            int arrow = on && "게임 시작".equals(s) ? 22 : 0;
            int tx = (int) (x + (bw - fm.stringWidth(s) - arrow) / 2), ty = (int) (y + bh / 2 + fm.getAscent() / 2 - 3 - (sub.isEmpty() ? 0 : 7));
            g.setColor(on ? mix(GOLD_TXT, Color.WHITE, hv * 0.3) : MUTED);
            g.drawString(s, tx, ty);
            if (arrow > 0) {                                          // ›
                double ax = tx + fm.stringWidth(s) + 10 + hv * 4, ay = ty - fm.getAscent() * 0.36;
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(ax, ay - 6, ax + 6, ay));
                g.draw(new Line2D.Double(ax + 6, ay, ax, ay + 6));
            }
            if (!sub.isEmpty()) {
                g.setFont(f(krSemi, 11.5f));
                FontMetrics sf = g.getFontMetrics();
                g.setColor(on ? alpha(GOLD_TXT, 180) : FAINT);
                g.drawString(sub, (int) (x + (bw - sf.stringWidth(sub)) / 2), ty + 18);
            }
            g.dispose();
        }
    }

    /** 홈페이지 「참여 안내」 같은 작은 단추 */
    static final class Pill extends JButton {
        final Anim hover = new Anim();
        boolean arrow = true;
        Pill(String text, Runnable r) {
            super(text);
            setContentAreaFilled(false); setBorderPainted(false); setFocusPainted(false); setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> r.run());
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover.target = 1; }
                @Override public void mouseExited(MouseEvent e) { hover.target = 0; }
            });
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            darkPill(g, 4, 4, w - 8, h - 8, h - 8, hover.v, true);
            g.setFont(f(krBold, 13.5f));
            FontMetrics fm = g.getFontMetrics();
            String s = getText();
            int tw = fm.stringWidth(s), tx = (w - tw - (arrow ? 14 : 0)) / 2, ty = h / 2 + fm.getAscent() / 2 - 2;
            g.setColor(GOLD_TXT);
            g.drawString(s, tx, ty);
            if (arrow) {
                double ax = tx + tw + 8 + hover.v * 2, ay = h / 2.0;
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(ax, ay - 4, ax + 4, ay));
                g.draw(new Line2D.Double(ax + 4, ay, ax, ay + 4));
            }
            g.dispose();
        }
    }

    // ───────────── 진행 막대 ─────────────
    static final class Line extends JProgressBar {
        double t;
        Line() { setOpaque(false); setBorderPainted(false); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D track = new RoundRectangle2D.Double(0, 0, w, h, h, h);
            g.setColor(new Color(0, 0, 0, 90)); g.fill(track);
            Shape old = g.getClip();
            g.clip(track);
            if (isIndeterminate()) {
                double x = ((t * 0.6) % 1.4 - 0.4) * w;
                g.setPaint(new LinearGradientPaint((float) x, 0, (float) (x + w * 0.4), 0, new float[]{0f, 0.5f, 1f},
                        new Color[]{new Color(255, 214, 130, 0), GOLD, new Color(255, 214, 130, 0)}));
                g.fillRect(0, 0, w, h);
            } else if (getMaximum() > 0 && getValue() > 0) {
                double fw = w * (double) getValue() / getMaximum();
                g.setPaint(new GradientPaint(0, 0, RING, (float) fw, 0, GOLD_L));
                g.fill(new RoundRectangle2D.Double(0, 0, fw, h, h, h));
            }
            g.setClip(old);
            g.dispose();
        }
    }

    // ───────────── 닉네임 칸 ─────────────
    static final class NameField extends JTextField {
        final String placeholder;
        NameField(String text, String placeholder) {
            super(text);
            this.placeholder = t(placeholder);   // 주아체에 없는 · 를 바꿔 둔다
            setOpaque(false);
            setBorder(new EmptyBorder(0, 52, 0, 14));
            setFont(f(krSemi, 15f));
            setForeground(PANEL_TXT);
            setCaretColor(GOLD_TXT);
            setSelectionColor(new Color(201, 154, 69, 110));
            setSelectedTextColor(Color.WHITE);
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) { repaint(); }
                @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
            });
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D r = new RoundRectangle2D.Double(0, 0, w, h, 14, 14);
            g.setColor(new Color(0, 0, 0, isFocusOwner() ? 110 : 85)); g.fill(r);
            g.setStroke(new BasicStroke(1.3f));
            g.setColor(isFocusOwner() ? new Color(255, 214, 130, 200) : new Color(243, 226, 190, 50));
            g.draw(new RoundRectangle2D.Double(.65, .65, w - 1.3, h - 1.3, 14, 14));
            String n = getText().trim();
            double d = h - 16;
            Ellipse2D av = new Ellipse2D.Double(9, 8, d, d);
            g.setPaint(new GradientPaint(9, 8, GOLD_L, 9, (float) (8 + d), GOLD_D));
            g.fill(av);
            g.setColor(new Color(0x2A1A05));
            g.setFont(f(krBold, 14f));
            String ini = n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase();
            FontMetrics fm = g.getFontMetrics();
            g.drawString(ini, (float) (9 + (d - fm.stringWidth(ini)) / 2), (float) (8 + d / 2 + fm.getAscent() / 2.0 - 2));
            g.dispose();
            super.paintComponent(g0);
            if (n.isEmpty() && !isFocusOwner()) {
                Graphics2D g2 = hq(g0);
                g2.setFont(getFont());
                g2.setColor(FAINT);
                g2.drawString(placeholder, 52, h / 2 + g2.getFontMetrics().getAscent() / 2 - 2);
                g2.dispose();
            }
        }
    }

    // ───────────── 켜고 끄는 단추 ─────────────
    static final class Toggle extends JCheckBox {
        final Anim a = new Anim();
        Toggle(String text, boolean on) {
            super(text, on);
            setOpaque(false); setFocusPainted(false);
            setFont(f(krSemi, 14f)); setForeground(PANEL_TXT);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            a.v = a.target = on ? 1 : 0;
            addItemListener(e -> a.target = isSelected() ? 1 : 0);
            setIcon(new Icon() {
                public void paintIcon(Component c, Graphics g0, int x, int y) {
                    Graphics2D g = hq(g0);
                    RoundRectangle2D tr = new RoundRectangle2D.Double(x, y, 40, 22, 22, 22);
                    g.setColor(mix(new Color(0x3A2E22), GOLD_D, a.v)); g.fill(tr);
                    g.setColor(alpha(RING, 140)); g.draw(new RoundRectangle2D.Double(x + .5, y + .5, 39, 21, 22, 22));
                    g.setColor(mix(new Color(0xBFAE90), Color.WHITE, a.v));
                    g.fill(new Ellipse2D.Double(x + 3 + a.v * 18, y + 3, 16, 16));
                    g.dispose();
                }
                public int getIconWidth() { return 40; }
                public int getIconHeight() { return 22; }
            });
            setIconTextGap(12);
        }
    }

    // ───────────── 메모리 고르기(나란한 칸) ─────────────
    static final class Seg extends JComponent {
        final int[] values; int selected; int hoverIdx = -1;
        IntConsumer onChange = v -> {};
        Seg(int[] values, int selected) {
            this.values = values; this.selected = selected;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { int i = idx(e.getX()); if (i >= 0) { Seg.this.selected = values[i]; onChange.accept(values[i]); repaint(); } }
                @Override public void mouseMoved(MouseEvent e) { int i = idx(e.getX()); if (i != hoverIdx) { hoverIdx = i; repaint(); } }
                @Override public void mouseExited(MouseEvent e) { hoverIdx = -1; repaint(); }
            };
            addMouseListener(m); addMouseMotionListener(m);
        }
        int idx(int x) { int i = x * values.length / Math.max(1, getWidth()); return i >= 0 && i < values.length ? i : -1; }
        int get() { return selected; }
        void set(int v) { for (int x : values) if (x == v) { selected = v; repaint(); return; } }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight(), n = values.length;
            g.setColor(new Color(0, 0, 0, 80));
            g.fill(new RoundRectangle2D.Double(0, 0, w, h, h, h));
            g.setColor(new Color(243, 226, 190, 40));
            g.draw(new RoundRectangle2D.Double(.5, .5, w - 1, h - 1, h, h));
            double cw = (double) w / n;
            g.setFont(f(krBold, 13.5f));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < n; i++) {
                RoundRectangle2D c = new RoundRectangle2D.Double(i * cw + 4, 4, cw - 8, h - 8, h - 8, h - 8);
                boolean sel = values[i] == selected;
                if (sel) {                                            // 홈페이지 .qt.on — 금빛 안쪽 테두리 · 빛
                    g.setColor(new Color(255, 226, 160, 40)); g.fill(c);
                    g.setColor(new Color(255, 214, 130, 240));
                    g.setStroke(new BasicStroke(1.5f));
                    g.draw(c);
                    g.setStroke(new BasicStroke(1f));
                } else if (i == hoverIdx) { g.setColor(new Color(255, 226, 160, 18)); g.fill(c); }
                String s = values[i] + "GB";
                g.setColor(sel ? ACTIVE : MUTED);
                g.drawString(s, (float) (i * cw + (cw - fm.stringWidth(s)) / 2), h / 2f + fm.getAscent() / 2f - 2);
            }
            g.dispose();
        }
    }

    /** 설정 안 「게임 폴더 열기」 등 */
    static JButton textButton(String text, Runnable r) {
        Pill p = new Pill(text, r);
        p.arrow = false;
        return p;
    }

    static JLabel label(String text, Font font, Color c) {
        JLabel l = new JLabel(text) {
            @Override public void setText(String s) { super.setText(t(s)); }
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = hq(g0);
                super.paintComponent(g);
                g.dispose();
            }
        };
        l.setFont(font);
        l.setForeground(c);
        return l;
    }

    // ───────────── 설정 패널(오른쪽에서 밀려 나옴) ─────────────
    static final class Drawer extends JPanel {
        final Anim open = new Anim();
        Drawer() { super(null); setOpaque(false); setVisible(false); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            g.setPaint(new GradientPaint(0, 0, new Color(0x241910), 0, h, new Color(0x160F09)));
            g.fillRect(0, 0, w, h);
            g.setColor(alpha(RING, 120));
            g.fillRect(0, 0, 1, h);
            g.setFont(f(krBold, 23f));
            g.setColor(PANEL_TXT);
            g.drawString("설정", 32, 64);
            g.setFont(f(krBold, 12.5f));
            g.setColor(MUTED);
            g.drawString("게임에 쓸 메모리", 32, 114);
            g.drawString("접속", 32, 224);
            g.drawString("폴더", 32, 302);
            g.dispose();
        }
    }
}
