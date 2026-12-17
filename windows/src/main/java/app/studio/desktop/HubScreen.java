package app.studio.desktop;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import javax.swing.text.JTextComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The first screen: one tile per section, each showing when it last made a video. */
final class HubScreen implements Main.Screen {
    static final String[] NAMES = {"اقتباسات", "Reel", "كورة", "بيت", "مواعيد النشر"};
    static final String[] SUBS = {"اقتباس عربي أو إنجليزي فوق صورة قائله", "فيديو من عنوان أو حدث", "أرقام وكويز",
            "شعر، قرآن، حديث، قصص", "تذكير بمواعيد نشر الشورتس وعدد المشتركين"};
    static final int[] TINTS = {0xFFE8B86D, 0xFFFF7A6B, 0xFF63D69A, 0xFF8FB4FF, 0xFFE07AD6};
    static final String[] FOLDER = {"Quotes", "Reel", "Kora", "Bayt"};
    /** Sections already on Windows; the others come in the next steps. */
    static final boolean[] READY = {true, false, false, false, false};

    private final ExecutorService ex = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "hub"); t.setDaemon(true); return t; });
    private final Tile[] tiles = new Tile[5];
    private JComponent view;

    @Override public JComponent view() {
        if (view != null) return view;
        Ui.Col col = Ui.col();
        col.maxWidth = 980;
        col.setBorder(new EmptyBorder(28, 28, 48, 28));

        JPanel ht = Ui.col();
        ((Ui.Col) ht).put(Ui.text("Studio", 34, Ui.TXT, true), 0);
        ((Ui.Col) ht).put(Ui.text("هتعمل إيه النهارده؟", 16, Ui.MUTE, false), 0);
        Ui.Pill keys = Ui.chip("مفاتيح API", false, this::showKeys);
        JPanel keysBox = new JPanel(new java.awt.BorderLayout());
        keysBox.setOpaque(false);
        keysBox.add(keys, java.awt.BorderLayout.NORTH);
        col.put(Ui.row(ht, keysBox), 0);

        JPanel grid = new JPanel(new GridLayout(2, 2, 14, 14));
        grid.setOpaque(false);
        grid.setComponentOrientation(Ui.RTL);
        for (int i = 0; i < 4; i++) grid.add(tiles[i] = new Tile(i, 210));
        col.put(grid, 26);
        col.put(tiles[4] = new Tile(4, 160), 14);
        view = Ui.scroll(col);
        return view;
    }

    @Override public void shown() { refreshLast(); }

    /** Studio's own record, or the newest video in that section's folder, whichever is later. */
    private void refreshLast() {
        tiles[4].last = READY[4] ? "" : "قريبًا على ويندوز";
        for (int i = 0; i < 4; i++) {
            tiles[i].last = READY[i] ? Ui.ago(Store.last(Store.SECTIONS[i])) : "قريبًا على ويندوز";
            tiles[i].repaint();
        }
        ex.execute(() -> {
            long[] t = new long[4];
            for (int i = 0; i < 4; i++) t[i] = Math.max(Store.last(Store.SECTIONS[i]), newest(FOLDER[i]));
            javax.swing.SwingUtilities.invokeLater(() -> {
                for (int i = 0; i < 4; i++) if (READY[i]) { tiles[i].last = Ui.ago(t[i]); tiles[i].repaint(); }
            });
        });
    }

    private static long newest(String folder) {
        File[] fs = Store.videos(folder).listFiles((d, n) -> n.toLowerCase().endsWith(".mp4"));
        long m = 0;
        if (fs != null) for (File f : fs) m = Math.max(m, f.lastModified());
        return m;
    }

    private void open(int i) {
        if (i == 0) Main.open(new QuotesScreen());
        else Ui.toast(view, "قسم «" + NAMES[i] + "» جاي في الخطوة الجاية على ويندوز.");
    }

    /** One key per section: each can be from a different Google account. */
    private void showKeys() {
        Ui.Col body = Ui.col();
        body.put(Ui.para("كل قسم له مفتاح Gemini خاص بيه، فممكن كل واحد يبقى من حساب جوجل مختلف ومحدش ياكل من حصة التاني.", 13.5f, Ui.MUTE, false), 0);
        JTextComponent[] f = new JTextComponent[4];
        for (int i = 0; i < 4; i++) {
            body.put(Ui.text(NAMES[i], 14, TINTS[i], true), 14);
            f[i] = Ui.field("AIza…", 1);
            f[i].setText(Store.key(Store.SECTIONS[i]));
            f[i].setComponentOrientation(java.awt.ComponentOrientation.LEFT_TO_RIGHT);
            body.put(f[i], 4);
        }
        javax.swing.JDialog[] d = new javax.swing.JDialog[1];
        body.put(Ui.buttons(
                Ui.button("حفظ", true, () -> {
                    for (int i = 0; i < 4; i++) Store.setKey(Store.SECTIONS[i], f[i].getText());
                    d[0].dispose();
                    Ui.toast(view, "اتحفظت");
                }),
                Ui.button("إلغاء", false, () -> d[0].dispose())), 4);
        d[0] = Ui.dialog(view, "مفاتيح API", body, 460);
        d[0].setVisible(true);
    }

    @Override public void hidden() { }

    // ------------------------------------------------------------------ the tile

    private final class Tile extends JComponent {
        final int i, minH;
        String last = "";
        boolean hover;

        Tile(int i, int minH) {
            this.i = i;
            this.minH = minH;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(READY[i] ? null : "قريبًا على ويندوز");
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(MouseEvent e) { open(Tile.this.i); }
            });
        }

        @Override public Dimension getPreferredSize() { return new Dimension(300, minH); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            int w = getWidth(), h = getHeight();
            int tint = TINTS[i];
            float dim = READY[i] ? 1f : 0.55f;
            RoundRectangle2D r = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 44, 44);
            g.setPaint(Scene.lin(0, 0, w, h, Gfx.alpha(tint, (hover ? 0.32f : 0.22f) * dim), Ui.CARD));
            g.fill(r);
            g.setColor(Gfx.c(Gfx.alpha(tint, (hover ? 0.6f : 0.35f) * dim)));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(r);

            int pad = 20;
            int glyphH = i == 4 ? 40 : 62;
            glyph(g, w - pad, pad, glyphH, Gfx.alpha(tint, dim));
            int y = pad + glyphH + (i == 4 ? 6 : 14);
            y = right(g, NAMES[i], Ui.font(true, 21), Ui.TXT, w - pad, y, w - 2 * pad);
            y = right(g, SUBS[i], Ui.font(false, 13), Ui.MUTE, w - pad, y, w - 2 * pad);
            right(g, last, Ui.font(true, 12), Gfx.alpha(tint, 0.95f * dim), w - pad, y + 6, w - 2 * pad);
            g.dispose();
        }

        /** Right-aligned text; returns the y under it. */
        private int right(Graphics2D g, String s, java.awt.Font f, int color, int x, int y, int maxW) {
            g.setFont(f);
            g.setColor(Gfx.c(color));
            FontMetrics fm = g.getFontMetrics();
            String t = s;
            while (Gfx.width(t, f) > maxW && t.length() > 4) t = t.substring(0, t.length() - 2);
            if (!t.equals(s)) t = t + "…";
            Gfx.drawRight(g, t, x, y + fm.getAscent());
            return y + fm.getHeight();
        }

        /** Each section's sign, drawn (not a font glyph, so it looks the same on every PC). */
        private void glyph(Graphics2D g, int right, int top, int h, int color) {
            Color c = Gfx.c(color);
            g.setColor(c);
            switch (i) {
                case 0: {   // a big quotation mark
                    g.setFont(Gfx.font("LibreBaskerville.ttf:700", 92));
                    FontMetrics fm = g.getFontMetrics();
                    Gfx.drawRight(g, "\u201D", right, top + 74);
                    break;
                }
                case 1: {   // play
                    Path2D.Float p = new Path2D.Float();
                    float s = 40, x = right - s, y = top + (h - s) / 2f;
                    p.moveTo(x + 4, y);
                    p.lineTo(x + s, y + s / 2);
                    p.lineTo(x + 4, y + s);
                    p.closePath();
                    g.fill(p);
                    break;
                }
                case 2: {   // a ball
                    float s = 44, x = right - s, y = top + (h - s) / 2f;
                    g.setStroke(new BasicStroke(3.2f));
                    g.draw(new Ellipse2D.Float(x, y, s, s));
                    Path2D.Float p = new Path2D.Float();
                    float cx = x + s / 2, cy = y + s / 2;
                    for (int k = 0; k < 5; k++) {
                        double a = -Math.PI / 2 + k * 2 * Math.PI / 5;
                        float px = cx + (float) Math.cos(a) * 9, py = cy + (float) Math.sin(a) * 9;
                        if (k == 0) p.moveTo(px, py); else p.lineTo(px, py);
                    }
                    p.closePath();
                    g.fill(p);
                    break;
                }
                case 3: {   // the word itself
                    g.setFont(Ui.font(true, 30));
                    FontMetrics fm = g.getFontMetrics();
                    Gfx.drawRight(g, "بيت", right, top + (h + fm.getAscent() - fm.getDescent()) / 2f);
                    break;
                }
                default: {   // a clock
                    float s = 32, x = right - s, y = top + (h - s) / 2f;
                    g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Ellipse2D.Float(x, y, s, s));
                    float cx = x + s / 2, cy = y + s / 2;
                    g.draw(new Line2D.Float(cx, cy, cx, cy - 9));
                    g.draw(new Line2D.Float(cx, cy, cx + 7, cy + 3));
                }
            }
        }
    }

}
