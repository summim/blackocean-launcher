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
 * 런처 화면 부품. 창 테두리 없이 직접 그린다(둥근 창 · 제목줄 · 배경 사진 · 로고 · 소식 카드 · 금색 시작 단추 · 설정 패널).
 * 움직임은 타이머 하나(30fps)로 돌리고, 창이 안 보이면(게임 중 트레이) 멈춘다.
 */
final class Ui {
    private Ui() {}

    // ── 색 ──
    static final Color GOLD = new Color(0xF2C661), GOLD_D = new Color(0xC8922E), GOLD_L = new Color(0xFFE6A3);
    static final Color INK = new Color(0x0B1320);
    static final Color TEXT = new Color(0xF1F3F7), DIM = new Color(0xA7B0C0), FAINT = new Color(0x6E7A8E);
    static final Color GLASS = new Color(10, 16, 28, 178), LINE = new Color(255, 255, 255, 28);
    static final Color GREEN = new Color(0x4ADE80), RED = new Color(0xF87171);

    // ── 글꼴 (Pretendard · Cinzel Decorative, 둘 다 OFL — res/fonts) ──
    static Font kr, krSemi, krBold, logo;
    static void loadFonts() {
        kr = load("/fonts/Pretendard-Regular.otf", new Font("Malgun Gothic", Font.PLAIN, 14));
        krSemi = load("/fonts/Pretendard-SemiBold.otf", new Font("Malgun Gothic", Font.BOLD, 14));
        krBold = load("/fonts/Pretendard-Bold.otf", new Font("Malgun Gothic", Font.BOLD, 14));
        logo = load("/fonts/CinzelDecorative-Black.ttf", new Font("Serif", Font.BOLD, 14));
    }
    private static Font load(String res, Font fallback) {
        try (InputStream in = Ui.class.getResourceAsStream(res)) {
            if (in == null) return fallback;
            Font f = Font.createFont(Font.TRUETYPE_FONT, in);
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(f);
            return f;
        } catch (Exception e) { Log.w("글꼴 못 읽음 " + res + ": " + e.getMessage()); return fallback; }
    }
    static Font f(Font base, float size) { return base.deriveFont(size); }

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

    /** 0..1 로 부드럽게 따라가는 값 */
    static final class Anim {
        double v, target;
        boolean step(double speed) { double d = target - v; if (Math.abs(d) < 0.002) { boolean ch = v != target; v = target; return ch; } v += d * speed; return true; }
    }

    static void glass(Graphics2D g, RoundRectangle2D r) {
        g.setColor(GLASS);
        g.fill(r);
        g.setPaint(new GradientPaint(0, (float) r.getY(), new Color(255, 255, 255, 18), 0, (float) (r.getY() + r.getHeight()), new Color(255, 255, 255, 0)));
        g.fill(r);
        g.setColor(LINE);
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Double(r.getX() + .5, r.getY() + .5, r.getWidth() - 1, r.getHeight() - 1, r.getArcWidth(), r.getArcHeight()));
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

    // ───────────── 소식 카드 ─────────────
    record Card(String tag, String title, String body, String date) {}

    // ───────────── 무대(배경 · 로고 · 상태 · 카드) ─────────────
    static final class Stage extends JPanel {
        final BufferedImage hero = image("/hero.jpg");
        BufferedImage heroScaled;
        double scaledFor = -1;
        int sw, sh;
        double t;                                // 초
        List<Card> cards = List.of();
        String serverText = "서버 상태 확인 중…";
        int serverState = 0;                     // 0 모름 · 1 열림 · 2 닫힘
        final Anim intro = new Anim();

        Stage() { super(null); setOpaque(true); setBackground(INK); intro.target = 1; }
        /** 부품이 겹친다(서랍 · 막) — 겹친 부품을 따로 다시 그리면 위에 있는 것이 비쳐 보이므로 끈다 */
        @Override public boolean isOptimizedDrawingEnabled() { return false; }

        /** 창 테두리(가는 선) — 자식 위에 그린다 */
        @Override protected void paintChildren(Graphics g0) {
            super.paintChildren(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(new Color(255, 255, 255, 30));
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            g.dispose();
        }

        BufferedImage buf;
        double dim;                              // 서랍이 열린 만큼 0..1 — 무대를 어둡게

        /** 배경 · 덮개 · 글 · 서랍 어둡게 하기를 한 장(불투명)으로 합성해 한 번에 그린다 */
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D out = (Graphics2D) g0;
            double scale = out.getTransform().getScaleX();
            int W = getWidth(), H = getHeight();
            int bw = (int) Math.ceil(W * scale), bh = (int) Math.ceil(H * scale);
            if (buf == null || buf.getWidth() != bw || buf.getHeight() != bh) buf = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = hq(buf.getGraphics());
            g.scale(scale, scale);
            if (heroScaled == null || scaledFor != scale || sw != W || sh != H) rebuild(W, H, scale);
            // 배경: 아주 천천히 흐르는 사진(30초에 한 번 왕복)
            if (heroScaled != null) {
                double pan = (Math.sin(t * 2 * Math.PI / 30.0) + 1) / 2;   // 0..1
                double extraW = heroScaled.getWidth() / scale - W, extraH = heroScaled.getHeight() / scale - H;
                AffineTransform at = g.getTransform();
                g.translate(-extraW * pan, -extraH * (0.35 + 0.3 * pan));   // 소수 자리까지 옮겨 부드럽게 흐른다
                g.scale(1 / scale, 1 / scale);
                g.drawImage(heroScaled, 0, 0, null);
                g.setTransform(at);
            } else { g.setColor(INK); g.fillRect(0, 0, W, H); }
            shade(g, W, H);

            float a = (float) intro.v;
            Composite old = g.getComposite();
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            paintLogo(g, 56, (int) (150 + (1 - a) * 18));
            paintServer(g, 60, 234);
            paintCards(g, 56, H - 212, W);
            g.setComposite(old);
            if (dim > 0.005) { g.setComposite(AlphaComposite.SrcOver); g.setColor(new Color(0, 0, 0, (int) (140 * dim))); g.fillRect(0, 0, W, H); }
            g.dispose();
            AffineTransform keep = out.getTransform();
            out.scale(1 / scale, 1 / scale);
            out.drawImage(buf, 0, 0, null);
            out.setTransform(keep);
        }

        void rebuild(int W, int H, double scale) {
            sw = W; sh = H; scaledFor = scale;
            if (hero != null) {
                // 창보다 6% 크게(흐를 자리) 덮기
                double s = Math.max(W * 1.06 / hero.getWidth(), H * 1.06 / hero.getHeight()) * scale;
                int iw = (int) Math.ceil(hero.getWidth() * s), ih = (int) Math.ceil(hero.getHeight() * s);
                heroScaled = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = heroScaled.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(hero, 0, 0, iw, ih, null);
                g.dispose();
            }
        }

        /** 글씨 자리를 어둡게 하는 덮개(왼쪽 · 아래 · 위 · 가장자리) */
        static void shade(Graphics2D g0, int W, int H) {
            Graphics2D g = (Graphics2D) g0.create();
            // 왼쪽 어둡게(로고 · 카드 자리)
            g.setPaint(new LinearGradientPaint(0, 0, W * 0.62f, 0, new float[]{0f, 0.55f, 1f},
                    new Color[]{new Color(6, 10, 18, 235), new Color(6, 10, 18, 150), new Color(6, 10, 18, 0)}));
            g.fillRect(0, 0, W, H);
            // 아래 어둡게
            g.setPaint(new LinearGradientPaint(0, H * 0.45f, 0, H, new float[]{0f, 1f},
                    new Color[]{new Color(4, 7, 13, 0), new Color(4, 7, 13, 230)}));
            g.fillRect(0, 0, W, H);
            // 위(제목줄) 살짝
            g.setPaint(new GradientPaint(0, 0, new Color(4, 7, 13, 170), 0, 90, new Color(4, 7, 13, 0)));
            g.fillRect(0, 0, W, 90);
            // 가장자리 어둡게(비네트)
            g.setPaint(new RadialGradientPaint(new Point2D.Double(W * 0.62, H * 0.42), (float) (W * 0.75),
                    new float[]{0.55f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(0, 0, 0, 120)}));
            g.fillRect(0, 0, W, H);
            g.dispose();
        }

        void paintLogo(Graphics2D g, int x, int y) {
            Font lf = f(logo, 88f);
            g.setFont(lf);
            String s = "PIRATES";
            FontMetrics fm = g.getFontMetrics();
            // 은은한 빛
            for (int i = 6; i >= 1; i--) {
                g.setColor(new Color(242, 180, 80, 7));
                g.drawString(s, x - i, y); g.drawString(s, x + i, y); g.drawString(s, x, y - i); g.drawString(s, x, y + i);
            }
            g.setColor(new Color(0, 0, 0, 150));
            g.drawString(s, x + 2, y + 4);
            g.setPaint(new LinearGradientPaint(0, y - fm.getAscent() * 0.8f, 0, y, new float[]{0f, 0.5f, 1f},
                    new Color[]{GOLD_L, GOLD, GOLD_D}));
            g.drawString(s, x, y);
            // 아래 선 · 부제
            int w = fm.stringWidth(s);
            g.setPaint(new LinearGradientPaint(x, 0, x + w, 0, new float[]{0f, 0.5f, 1f},
                    new Color[]{new Color(242, 198, 97, 0), new Color(242, 198, 97, 200), new Color(242, 198, 97, 0)}));
            g.fillRect(x, y + 18, w, 1);
            g.setFont(f(krSemi, 17f));
            g.setColor(TEXT);
            g.drawString("끝없는 바다, 당신의 깃발을 올려라", x + 2, y + 50);
        }

        void paintServer(Graphics2D g, int x, int y) {
            g.setFont(f(krSemi, 13f));
            FontMetrics fm = g.getFontMetrics();
            int w = fm.stringWidth(serverText) + 40, h = 30;
            RoundRectangle2D pill = new RoundRectangle2D.Double(x, y, w, h, h, h);
            g.setColor(new Color(8, 14, 24, 170)); g.fill(pill);
            g.setColor(LINE); g.draw(pill);
            Color dot = serverState == 1 ? GREEN : serverState == 2 ? RED : FAINT;
            double pulse = serverState == 1 ? (Math.sin(t * 3) + 1) / 2 : 0;
            g.setColor(new Color(dot.getRed(), dot.getGreen(), dot.getBlue(), (int) (60 * pulse)));
            g.fill(new Ellipse2D.Double(x + 9 - 4 * pulse, y + 10 - 4 * pulse, 10 + 8 * pulse, 10 + 8 * pulse));
            g.setColor(dot);
            g.fill(new Ellipse2D.Double(x + 11, y + 12, 7, 7));
            g.setColor(TEXT);
            g.drawString(serverText, x + 28, y + 20);
        }

        void paintCards(Graphics2D g, int x, int y, int W) {
            if (cards.isEmpty()) return;
            g.setFont(f(krBold, 12f));
            g.setColor(DIM);
            g.drawString("소식", x + 2, y - 12);
            int cw = 236, ch = 132, gap = 14;
            int n = Math.min(cards.size(), 3);
            for (int i = 0; i < n; i++) {
                Card c = cards.get(i);
                int cx = x + i * (cw + gap);
                RoundRectangle2D r = new RoundRectangle2D.Double(cx, y, cw, ch, 16, 16);
                glass(g, r);
                // 태그
                g.setFont(f(krBold, 11f));
                FontMetrics tf = g.getFontMetrics();
                String tag = c.tag() == null || c.tag().isBlank() ? "공지" : c.tag();
                int tw = tf.stringWidth(tag) + 16;
                Color tc = tag.contains("업데이트") ? GOLD : tag.contains("이벤트") ? new Color(0x7DD3FC) : tag.contains("점검") ? RED : new Color(0xC4B5FD);
                g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 40));
                g.fill(new RoundRectangle2D.Double(cx + 16, y + 16, tw, 20, 20, 20));
                g.setColor(tc);
                g.drawString(tag, cx + 24, y + 30);
                if (c.date() != null && !c.date().isBlank()) {
                    g.setFont(f(kr, 11f));
                    g.setColor(FAINT);
                    FontMetrics df = g.getFontMetrics();
                    g.drawString(c.date(), cx + cw - 16 - df.stringWidth(c.date()), y + 30);
                }
                g.setFont(f(krBold, 15f));
                g.setColor(TEXT);
                FontMetrics hf = g.getFontMetrics();
                List<String> tl = wrap(c.title(), hf, cw - 32, 1);
                g.drawString(tl.get(0), cx + 16, y + 62);
                g.setFont(f(kr, 12.5f));
                g.setColor(DIM);
                FontMetrics bf = g.getFontMetrics();
                int ly = y + 86;
                for (String l : wrap(c.body() == null ? "" : c.body(), bf, cw - 32, 3)) { g.drawString(l, cx + 16, ly); ly += 19; }
            }
        }
    }

    // ───────────── 제목줄 단추(— · ✕ · 톱니) ─────────────
    static final class IconButton extends JButton {
        final String kind; final Anim hover = new Anim();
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
                RoundRectangle2D r = new RoundRectangle2D.Double(0, 0, w, h, 14, 14);
                g.setColor(new Color(255, 255, 255, (int) (14 + 22 * hv))); g.fill(r);
                g.setColor(new Color(255, 255, 255, (int) (40 + 40 * hv))); g.draw(new RoundRectangle2D.Double(.5, .5, w - 1, h - 1, 14, 14));
                gear(g, w / 2.0, h / 2.0, 11, t(hv));
            } else {
                if (hv > 0) {
                    g.setColor(kind.equals("close") ? new Color(232, 17, 35, (int) (230 * hv)) : new Color(255, 255, 255, (int) (28 * hv)));
                    g.fillRect(0, 0, w, h);
                }
                g.setColor(TEXT);
                g.setStroke(new BasicStroke(1.2f));
                double cx = w / 2.0, cy = h / 2.0;
                if (kind.equals("close")) { g.draw(new Line2D.Double(cx - 5, cy - 5, cx + 5, cy + 5)); g.draw(new Line2D.Double(cx + 5, cy - 5, cx - 5, cy + 5)); }
                else g.draw(new Line2D.Double(cx - 5, cy, cx + 5, cy));
            }
            g.dispose();
        }
        static double t(float hv) { return hv * Math.PI / 6; }
        static void gear(Graphics2D g, double cx, double cy, double r, double rot) {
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
            g.setColor(TEXT);
            g.fill(a);
        }
    }

    // ───────────── 금색 시작 단추 ─────────────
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
            double hv = on ? hover.v : 0, pv = on ? press.v : 0;
            double inset = pv * 1.5;
            RoundRectangle2D r = new RoundRectangle2D.Double(inset, inset, w - inset * 2, h - inset * 2, 14, 14);
            if (on) {
                // 바깥 빛
                for (int i = 0; i < 6; i++) {
                    g.setColor(new Color(242, 190, 80, (int) ((10 + 16 * hv) * (6 - i) / 6)));
                    g.fill(new RoundRectangle2D.Double(-i * 1.5 + 3, -i * 1.5 + 4, w + i * 3 - 6, h + i * 3 - 6, 18 + i * 2, 18 + i * 2));
                }
                g.setPaint(new LinearGradientPaint(0, 0, 0, h, new float[]{0f, 0.48f, 0.52f, 1f},
                        new Color[]{mix(GOLD_L, Color.WHITE, hv * 0.25), mix(GOLD, GOLD_L, hv * 0.2), mix(new Color(0xE3A842), GOLD, hv * 0.2), GOLD_D}));
                g.fill(r);
                // 반짝 띠가 지나감
                double sx = ((t * 0.45) % 1.6 - 0.3) * w;
                Shape old = g.getClip();
                g.clip(r);
                g.setPaint(new LinearGradientPaint((float) sx - 60, 0, (float) sx + 60, 0, new float[]{0f, 0.5f, 1f},
                        new Color[]{new Color(255, 255, 255, 0), new Color(255, 255, 255, (int) (60 + 40 * hv)), new Color(255, 255, 255, 0)}));
                g.fill(r);
                g.setClip(old);
                g.setColor(new Color(255, 255, 255, 120));
                g.draw(new RoundRectangle2D.Double(inset + .5, inset + .5, w - inset * 2 - 1, h - inset * 2 - 1, 14, 14));
            } else {
                g.setColor(new Color(255, 255, 255, 22));
                g.fill(r);
                g.setColor(new Color(255, 255, 255, 40));
                g.draw(new RoundRectangle2D.Double(inset + .5, inset + .5, w - inset * 2 - 1, h - inset * 2 - 1, 14, 14));
            }
            g.setFont(f(krBold, 21f));
            FontMetrics fm = g.getFontMetrics();
            String s = getText();
            int tx = (w - fm.stringWidth(s)) / 2, ty = h / 2 + fm.getAscent() / 2 - 3 - (sub.isEmpty() ? 0 : 7);
            if (on) { g.setColor(new Color(255, 240, 200, 120)); g.drawString(s, tx, ty + 1); }
            g.setColor(on ? new Color(0x2A1A05) : DIM);
            g.drawString(s, tx, ty);
            if (!sub.isEmpty()) {
                g.setFont(f(krSemi, 11.5f));
                FontMetrics sf = g.getFontMetrics();
                g.setColor(on ? new Color(0x5A3C10) : FAINT);
                g.drawString(sub, (w - sf.stringWidth(sub)) / 2, ty + 18);
            }
            g.dispose();
        }
    }

    static Color mix(Color a, Color b, double k) {
        k = Math.max(0, Math.min(1, k));
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * k), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * k), (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * k));
    }

    // ───────────── 진행 막대 ─────────────
    static final class Line extends JProgressBar {
        double t;
        Line() { setOpaque(false); setBorderPainted(false); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D track = new RoundRectangle2D.Double(0, 0, w, h, h, h);
            g.setColor(new Color(255, 255, 255, 26)); g.fill(track);
            Shape old = g.getClip();
            g.clip(track);
            if (isIndeterminate()) {
                double x = ((t * 0.6) % 1.4 - 0.4) * w;
                g.setPaint(new LinearGradientPaint((float) x, 0, (float) (x + w * 0.4), 0, new float[]{0f, 0.5f, 1f},
                        new Color[]{new Color(242, 198, 97, 0), GOLD, new Color(242, 198, 97, 0)}));
                g.fillRect(0, 0, w, h);
            } else if (getMaximum() > 0 && getValue() > 0) {
                double fw = w * (double) getValue() / getMaximum();
                g.setPaint(new GradientPaint(0, 0, GOLD_D, (float) fw, 0, GOLD_L));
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
            this.placeholder = placeholder;
            setOpaque(false);
            setBorder(new EmptyBorder(0, 52, 0, 14));
            setFont(f(krSemi, 15f));
            setForeground(TEXT);
            setCaretColor(GOLD);
            setSelectionColor(new Color(242, 198, 97, 90));
            setSelectedTextColor(Color.WHITE);
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) { repaint(); }
                @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
            });
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = hq(g0);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D r = new RoundRectangle2D.Double(0, 0, w, h, 12, 12);
            g.setColor(new Color(255, 255, 255, isFocusOwner() ? 30 : 18)); g.fill(r);
            g.setColor(isFocusOwner() ? new Color(242, 198, 97, 170) : new Color(255, 255, 255, 36));
            g.draw(new RoundRectangle2D.Double(.5, .5, w - 1, h - 1, 12, 12));
            // 얼굴 동그라미(첫 글자)
            String n = getText().trim();
            double d = h - 14;
            Ellipse2D av = new Ellipse2D.Double(8, 7, d, d);
            g.setPaint(new GradientPaint(8, 7, GOLD_L, 8, (float) (7 + d), GOLD_D));
            g.fill(av);
            g.setColor(new Color(0x2A1A05));
            g.setFont(f(krBold, 14f));
            String ini = n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase();
            FontMetrics fm = g.getFontMetrics();
            g.drawString(ini, (float) (8 + (d - fm.stringWidth(ini)) / 2), (float) (7 + d / 2 + fm.getAscent() / 2.0 - 2));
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
            setFont(f(krSemi, 14f)); setForeground(TEXT);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            a.v = a.target = on ? 1 : 0;
            addItemListener(e -> a.target = isSelected() ? 1 : 0);
            setIcon(new Icon() {
                public void paintIcon(Component c, Graphics g0, int x, int y) {
                    Graphics2D g = hq(g0);
                    RoundRectangle2D tr = new RoundRectangle2D.Double(x, y, 40, 22, 22, 22);
                    g.setColor(mix(new Color(0x3A4456), GOLD_D, a.v)); g.fill(tr);
                    double kx = x + 3 + a.v * 18;
                    g.setColor(Color.WHITE);
                    g.fill(new Ellipse2D.Double(kx, y + 3, 16, 16));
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
            g.setColor(new Color(255, 255, 255, 16));
            g.fill(new RoundRectangle2D.Double(0, 0, w, h, 12, 12));
            double cw = (double) w / n;
            g.setFont(f(krSemi, 13.5f));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < n; i++) {
                RoundRectangle2D c = new RoundRectangle2D.Double(i * cw + 3, 3, cw - 6, h - 6, 9, 9);
                boolean sel = values[i] == selected;
                if (sel) { g.setPaint(new GradientPaint(0, 0, GOLD_L, 0, h, GOLD_D)); g.fill(c); }
                else if (i == hoverIdx) { g.setColor(new Color(255, 255, 255, 20)); g.fill(c); }
                String s = values[i] + "GB";
                g.setColor(sel ? new Color(0x2A1A05) : TEXT);
                g.drawString(s, (float) (i * cw + (cw - fm.stringWidth(s)) / 2), h / 2f + fm.getAscent() / 2f - 2);
            }
            g.dispose();
        }
    }

    /** 밑줄 글자 단추(설정 안 「게임 폴더 열기」 등) */
    static JButton textButton(String text, Runnable r) {
        JButton b = new JButton(text) {
            final Anim h = new Anim();
            {
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { h.target = 1; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { h.target = 0; repaint(); }
                });
            }
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = hq(g0);
                int w = getWidth(), hh = getHeight();
                RoundRectangle2D rr = new RoundRectangle2D.Double(0, 0, w, hh, 10, 10);
                g.setColor(new Color(255, 255, 255, h.target > 0 ? 30 : 16)); g.fill(rr);
                g.setColor(new Color(255, 255, 255, 34)); g.draw(new RoundRectangle2D.Double(.5, .5, w - 1, hh - 1, 10, 10));
                g.setFont(f(krSemi, 13f));
                FontMetrics fm = g.getFontMetrics();
                g.setColor(TEXT);
                g.drawString(getText(), (w - fm.stringWidth(getText())) / 2, hh / 2 + fm.getAscent() / 2 - 2);
                g.dispose();
            }
        };
        b.setContentAreaFilled(false); b.setBorderPainted(false); b.setFocusPainted(false); b.setOpaque(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> r.run());
        return b;
    }

    static JLabel label(String text, Font font, Color c) {
        JLabel l = new JLabel(text) {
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
            g.setColor(new Color(9, 13, 22, 250));
            g.fillRect(0, 0, w, h);
            g.setColor(LINE);
            g.drawLine(0, 0, 0, h);
            g.setFont(f(krBold, 22f));
            g.setColor(TEXT);
            g.drawString("설정", 32, 62);
            g.setFont(f(krBold, 12f));
            g.setColor(DIM);
            g.drawString("게임에 쓸 메모리", 32, 112);
            g.drawString("접속", 32, 222);
            g.drawString("폴더", 32, 300);
            g.dispose();
        }
    }
}
