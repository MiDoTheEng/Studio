package app.studio.desktop;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.ComponentOrientation;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The look of every screen: the same dark colours, Cairo font, pills, cards and fields as the Android app. */
final class Ui {
    static final int BG = 0xFF0B0B0F, CARD = 0xFF16161D, CARD2 = 0xFF1E1E27, LINE = 0xFF2A2A35,
            GOLD = 0xFFE8B86D, TXT = 0xFFF2EEE6, MUTE = 0xFF8E8A99, RED = 0xFFFF6B6B, GREEN = 0xFF7FD99A;

    static final ComponentOrientation RTL = ComponentOrientation.RIGHT_TO_LEFT;

    private Ui() {}

    static Color c(int argb) { return new Color(argb, true); }

    static Font font(boolean bold, float size) { return Gfx.font(bold ? "Cairo.ttf:700" : "Cairo.ttf:400", size); }

    // ================================================================== text

    static Label text(String s, float size, int color, boolean bold) {
        Label l = new Label(s);
        l.setFont(font(bold, size));
        l.setForeground(c(color));
        return l;
    }

    /** One line of text, right-aligned for Arabic (left for English), measured the way it is drawn. */
    static class Label extends JComponent {
        private String text;

        Label(String s) { text = s == null ? "" : s; setComponentOrientation(RTL); }

        void setText(String s) { text = s == null ? "" : s; revalidate(); repaint(); }

        String getText() { return text; }

        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            Insets in = getInsets();
            return new Dimension(Math.round(Gfx.width(text, getFont())) + 2 + in.left + in.right, fm.getHeight() + in.top + in.bottom);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            g.setFont(getFont());
            g.setColor(getForeground());
            FontMetrics fm = g.getFontMetrics();
            Insets in = getInsets();
            float y = in.top + fm.getAscent();
            if (getComponentOrientation().isLeftToRight()) g.drawString(text, in.left, y);
            else Gfx.drawRight(g, text, getWidth() - in.right - 1, y);
            g.dispose();
        }
    }

    /** A paragraph that wraps (labels don't). */
    static JTextArea para(String s, float size, int color, boolean bold) {
        JTextArea a = new JTextArea(s) {
            @Override public void paintComponent(Graphics g) { Gfx.quality((Graphics2D) g); super.paintComponent(g); }
        };
        a.setFont(font(bold, size));
        a.setForeground(c(color));
        a.setOpaque(false);
        a.setEditable(false);
        a.setFocusable(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setBorder(null);
        a.setComponentOrientation(TextBlock.hasRtl(s) || s.isEmpty() ? RTL : ComponentOrientation.LEFT_TO_RIGHT);
        a.setCursor(Cursor.getDefaultCursor());
        return a;
    }

    static void setPara(JTextArea a, String s) {
        a.setText(s);
        a.setComponentOrientation(TextBlock.hasRtl(s) || s.isEmpty() ? RTL : ComponentOrientation.LEFT_TO_RIGHT);
        a.revalidate();
    }

    // ================================================================== pills (chips and buttons)

    /** A rounded, clickable pill: a chip (on / off) or a button (gold = the main action). */
    static class Pill extends JComponent {
        String label;
        boolean on, primary, hover, press;
        Font labelFont;
        final int padX, padY;
        Runnable action;

        Pill(String label, boolean on, boolean primary, float size, int padX, int padY, Runnable action) {
            this.label = label;
            this.on = on;
            this.primary = primary;
            this.padX = padX;
            this.padY = padY;
            this.action = action;
            this.labelFont = font(true, size);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFocusable(true);
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; press = false; repaint(); }
                @Override public void mousePressed(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) { press = true; repaint(); } }
                @Override public void mouseReleased(MouseEvent e) {
                    boolean was = press;
                    press = false;
                    repaint();
                    if (was && contains(e.getPoint()) && Pill.this.action != null && isEnabled()) Pill.this.action.run();
                }
            });
            getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "go");
            getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "go");
            getActionMap().put("go", new javax.swing.AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { if (Pill.this.action != null && isEnabled()) Pill.this.action.run(); }
            });
        }

        void setOn(boolean v) { on = v; repaint(); }

        void setLabel(String s) { label = s; revalidate(); repaint(); }

        void setLabelFont(Font f) { labelFont = f; revalidate(); repaint(); }

        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(labelFont);
            return new Dimension(Math.round(Gfx.width(label, labelFont)) + padX * 2, fm.getHeight() + padY * 2);
        }

        @Override public Dimension getMaximumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D r = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, h, h);
            int bg, fg, edge;
            if (primary) { bg = GOLD; fg = 0xFF16110A; edge = GOLD; }
            else if (on) { bg = GOLD; fg = 0xFF16110A; edge = GOLD; }
            else { bg = CARD2; fg = TXT; edge = LINE; }
            if (!isEnabled()) { bg = CARD2; fg = MUTE; edge = LINE; }
            Color b = c(bg);
            if (press) b = b.darker();
            else if (hover && isEnabled()) b = (primary || on) ? brighter(b, 0.08f) : c(0xFF262631);
            g.setColor(b);
            g.fill(r);
            g.setColor(c(edge));
            g.setStroke(new BasicStroke(1f));
            g.draw(r);
            if (isFocusOwner()) {
                g.setColor(c(Gfx.alpha(GOLD, 0.6f)));
                g.draw(new RoundRectangle2D.Float(2, 2, w - 4, h - 4, h - 3, h - 3));
            }
            g.setFont(labelFont);
            g.setColor(c(fg));
            FontMetrics fm = g.getFontMetrics();
            Gfx.drawCentre(g, label, w / 2f, (h - fm.getHeight()) / 2f + fm.getAscent());
            g.dispose();
        }
    }

    static Color brighter(Color c, float k) {
        return new Color(Math.min(255, Math.round(c.getRed() + (255 - c.getRed()) * k)),
                Math.min(255, Math.round(c.getGreen() + (255 - c.getGreen()) * k)),
                Math.min(255, Math.round(c.getBlue() + (255 - c.getBlue()) * k)));
    }

    static Pill chip(String s, boolean on, Runnable action) { return new Pill(s, on, false, 13.5f, 14, 5, action); }

    static Pill button(String s, boolean primary, Runnable action) { return new Pill(s, false, primary, 14.5f, 22, 8, action); }

    // ================================================================== fields

    /** A text box with a soft placeholder; one line (Enter = action) or several. */
    static JTextComponent field(String placeholder, int lines) {
        JTextComponent f;
        if (lines <= 1) {
            f = new JTextField() {
                @Override protected void paintComponent(Graphics g) { fillBox(this, g); super.paintComponent(g); hint(this, g, placeholder); }
            };
        } else {
            JTextArea a = new JTextArea(lines, 20) {
                @Override protected void paintComponent(Graphics g) { fillBox(this, g); super.paintComponent(g); hint(this, g, placeholder); }
            };
            a.setLineWrap(true);
            a.setWrapStyleWord(true);
            f = a;
        }
        f.setFont(font(false, 14.5f));
        f.setForeground(c(TXT));
        f.setBackground(new Color(0, 0, 0, 0));   // the rounded box is drawn by fillBox, so no theme draws a square one
        f.setCaretColor(c(GOLD));
        f.setSelectionColor(c(0x66E8B86D));
        f.setComponentOrientation(RTL);
        f.setBorder(BorderFactory.createCompoundBorder(new RoundBorder(LINE, 14), new EmptyBorder(7, 12, 7, 12)));
        f.setOpaque(false);
        return f;
    }

    private static void fillBox(JTextComponent f, Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Gfx.quality(g);
        g.setColor(c(CARD2));
        g.fill(new RoundRectangle2D.Float(0.5f, 0.5f, f.getWidth() - 1, f.getHeight() - 1, 28, 28));
        g.dispose();
    }

    private static void hint(JTextComponent f, Graphics g0, String placeholder) {
        if (!f.getText().isEmpty() || placeholder == null) return;
        Graphics2D g = (Graphics2D) g0.create();
        Gfx.quality(g);
        g.setColor(c(MUTE));
        g.setFont(f.getFont());
        Insets in = f.getInsets();
        FontMetrics fm = g.getFontMetrics();
        int y = in.top + fm.getAscent();
        boolean rtl = !f.getComponentOrientation().isLeftToRight();
        if (rtl) Gfx.drawRight(g, placeholder, f.getWidth() - in.right, y);
        else g.drawString(placeholder, in.left, y);
        g.dispose();
    }

    /** Text direction follows what's typed: Arabic right-to-left, English left-to-right. */
    static void autoDirection(JTextComponent f) {
        onChange(f, s -> {
            ComponentOrientation o = s.trim().isEmpty() || TextBlock.hasRtl(s) ? RTL : ComponentOrientation.LEFT_TO_RIGHT;
            if (!o.equals(f.getComponentOrientation())) { f.setComponentOrientation(o); f.repaint(); }
        });
    }

    static void onChange(JTextComponent f, Consumer<String> fn) {
        f.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { fn.accept(f.getText()); }
            @Override public void removeUpdate(DocumentEvent e) { fn.accept(f.getText()); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
    }

    /** A rounded field background and edge (the field itself is drawn transparent on top). */
    static final class RoundBorder implements javax.swing.border.Border {
        private final int color, radius;

        RoundBorder(int color, int radius) { this.color = color; this.radius = radius; }

        @Override public void paintBorder(Component cmp, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            RoundRectangle2D r = new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, w - 1, h - 1, radius * 2, radius * 2);
            g.setColor(c(cmp.hasFocus() ? Gfx.alpha(GOLD, 0.8f) : color));
            g.draw(r);
            g.dispose();
        }

        @Override public Insets getBorderInsets(Component c) { return new Insets(1, 1, 1, 1); }

        @Override public boolean isBorderOpaque() { return false; }
    }

    // ================================================================== panels

    /** A panel with a rounded background (and an optional edge). */
    static class Round extends JPanel {
        int bg, edge, radius;

        Round(LayoutManager lm, int bg, int edge, int radius) {
            super(lm);
            this.bg = bg;
            this.edge = edge;
            this.radius = radius;
            setOpaque(false);
            setComponentOrientation(RTL);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Gfx.quality(g);
            RoundRectangle2D r = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, radius * 2, radius * 2);
            g.setColor(c(bg));
            g.fill(r);
            if (edge != 0) { g.setColor(c(edge)); g.draw(r); }
            g.dispose();
        }
    }

    static Round card(JComponent inner) {
        Round r = new Round(new BorderLayout(), CARD, LINE, 18);
        r.setBorder(new EmptyBorder(14, 16, 14, 16));
        r.add(inner);
        return r;
    }

    /** A column: every child as wide as the column, one under the other. */
    static Col col() { return new Col(); }

    static final class Col extends JPanel implements Scrollable {
        int maxWidth;   // 0 = any width; otherwise the content is centred at most this wide

        Col() {
            super(new Stack());
            setOpaque(false);
            setComponentOrientation(RTL);
        }

        /** Adds a child with this much space above it. */
        Col put(Component c, int gapAbove) {
            if (c instanceof JComponent) ((JComponent) c).putClientProperty("gap", gapAbove);
            super.add(c);
            return this;
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 28; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return Math.max(28, r.height - 60); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** The column's layout: full width, each child as tall as it wants to be at that width. */
    static final class Stack implements LayoutManager {
        @Override public void addLayoutComponent(String name, Component comp) { }
        @Override public void removeLayoutComponent(Component comp) { }

        private static int gap(Component c) {
            Object g = c instanceof JComponent ? ((JComponent) c).getClientProperty("gap") : null;
            return g instanceof Integer ? (Integer) g : 0;
        }

        private static int[] area(Container p) {
            Insets in = p.getInsets();
            int w = p.getWidth() - in.left - in.right;
            int max = p instanceof Col ? ((Col) p).maxWidth : 0;
            int cw = max > 0 ? Math.min(w, max) : w;
            return new int[]{in.left + (w - cw) / 2, cw};
        }

        private static int heightAt(Component c, int w) {
            if (!c.isVisible()) return 0;
            if (w > 0 && c.getWidth() != w) c.setSize(w, Math.max(1, c.getHeight()));
            if (c instanceof Container) ((Container) c).doLayout();
            return c.getPreferredSize().height;
        }

        @Override public Dimension preferredLayoutSize(Container p) {
            Insets in = p.getInsets();
            int w = area(p)[1];
            int h = in.top + in.bottom, mw = 0;
            for (Component c : p.getComponents()) {
                if (!c.isVisible()) continue;
                h += gap(c) + heightAt(c, w);
                mw = Math.max(mw, c.getPreferredSize().width);
            }
            return new Dimension(w > 0 ? p.getWidth() : mw + in.left + in.right, h);
        }

        @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(0, 0); }

        @Override public void layoutContainer(Container p) {
            int[] a = area(p);
            int y = p.getInsets().top;
            for (Component c : p.getComponents()) {
                if (!c.isVisible()) continue;
                y += gap(c);
                int h = heightAt(c, a[1]);
                c.setBounds(a[0], y, a[1], h);
                y += h;
            }
        }
    }

    /** A row of chips (or tiles) that wraps onto more lines, right to left. */
    static JPanel wrap(int hgap, int vgap) {
        JPanel p = new JPanel(new WrapLayout(FlowLayout.LEADING, hgap, vgap));
        p.setOpaque(false);
        p.setComponentOrientation(RTL);
        return p;
    }

    /** FlowLayout that grows taller when its items wrap (so it works inside a column). */
    static final class WrapLayout extends FlowLayout {
        WrapLayout(int align, int hgap, int vgap) { super(align, hgap, vgap); }

        @Override public Dimension preferredLayoutSize(Container target) { return size(target); }

        @Override public Dimension minimumLayoutSize(Container target) { return size(target); }

        private Dimension size(Container target) {
            synchronized (target.getTreeLock()) {
                int tw = target.getWidth();
                if (tw == 0) tw = Integer.MAX_VALUE;
                Insets in = target.getInsets();
                int maxW = tw - in.left - in.right;
                int w = 0, h = 0, rowW = 0, rowH = 0;
                for (Component m : target.getComponents()) {
                    if (!m.isVisible()) continue;
                    Dimension d = m.getPreferredSize();
                    if (rowW > 0 && rowW + getHgap() + d.width > maxW) {
                        w = Math.max(w, rowW);
                        h += rowH + getVgap();
                        rowW = 0;
                        rowH = 0;
                    }
                    rowW += (rowW > 0 ? getHgap() : 0) + d.width;
                    rowH = Math.max(rowH, d.height);
                }
                w = Math.max(w, rowW);
                h += rowH;
                return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
            }
        }

        @Override public void layoutContainer(Container target) {
            synchronized (target.getTreeLock()) {
                Insets in = target.getInsets();
                int maxW = target.getWidth() - in.left - in.right;
                boolean rtl = !target.getComponentOrientation().isLeftToRight();
                int x = 0, y = in.top, rowH = 0;
                for (Component m : target.getComponents()) {
                    if (!m.isVisible()) continue;
                    Dimension d = m.getPreferredSize();
                    if (x > 0 && x + getHgap() + d.width > maxW) {
                        x = 0;
                        y += rowH + getVgap();
                        rowH = 0;
                    }
                    if (x > 0) x += getHgap();
                    int left = rtl ? target.getWidth() - in.right - x - d.width : in.left + x;
                    m.setBounds(left, y, d.width, d.height);
                    x += d.width;
                    rowH = Math.max(rowH, d.height);
                }
            }
        }
    }

    /** A row: `start` items on the right (Arabic start), `end` items on the left. */
    static JPanel row(Component start, Component end) {
        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setOpaque(false);
        p.setComponentOrientation(RTL);
        if (start != null) p.add(start, BorderLayout.CENTER);
        if (end != null) p.add(end, BorderLayout.LINE_END);
        return p;
    }

    /** Things side by side, from the right. */
    static JPanel line(int gap, Component... items) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEADING, gap, 0));
        p.setOpaque(false);
        p.setComponentOrientation(RTL);
        for (Component c : items) p.add(c);
        // FlowLayout adds its gap at the edges too: pull it back so the row lines up with the rest
        p.setBorder(new EmptyBorder(0, -gap, 0, -gap));
        return p;
    }

    static JScrollPane scroll(JComponent view) {
        JScrollPane sp = new JScrollPane(view, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setComponentOrientation(RTL);
        sp.getVerticalScrollBar().setUnitIncrement(28);
        return sp;
    }

    /** A labelled slider that reports only when you let go. */
    static JComponent slider(String label, int max, int value, IntConsumer onRelease) {
        JSlider s = new JSlider(0, max, Math.max(0, Math.min(max, value)));
        s.setOpaque(false);
        s.setComponentOrientation(RTL);
        s.setFocusable(false);
        s.addChangeListener(e -> { if (!s.getValueIsAdjusting()) onRelease.accept(s.getValue()); });
        JPanel p = row(s, text(label, 13, MUTE, false));
        p.setBorder(new EmptyBorder(4, 0, 0, 0));
        return p;
    }

    // ================================================================== messages

    /** A short message at the bottom of the window that goes away by itself. */
    static void toast(Component anywhere, String msg) {
        JRootPane root = SwingUtilities.getRootPane(anywhere);
        if (root == null) return;
        JLayeredPane lp = root.getLayeredPane();
        Label l = new Label(msg) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                Gfx.quality(g);
                g.setColor(c(0xF0262631));
                g.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), getHeight(), getHeight()));
                g.setFont(getFont());
                g.setColor(getForeground());
                FontMetrics fm = g.getFontMetrics();
                Gfx.drawCentre(g, getText(), getWidth() / 2f, (getHeight() - fm.getHeight()) / 2f + fm.getAscent());
                g.dispose();
            }
        };
        l.setFont(font(true, 14));
        l.setForeground(c(TXT));
        l.setBorder(new EmptyBorder(10, 22, 10, 22));
        Dimension d = l.getPreferredSize();
        int w = Math.min(d.width, lp.getWidth() - 40);
        l.setBounds((lp.getWidth() - w) / 2, lp.getHeight() - d.height - 34, w, d.height);
        lp.add(l, JLayeredPane.POPUP_LAYER);
        lp.repaint();
        Timer t = new Timer(Math.max(2600, msg.length() * 60), e -> { lp.remove(l); lp.repaint(); });
        t.setRepeats(false);
        t.start();
    }

    /** A dark dialog with a body and buttons along the bottom (the first one is the main one). */
    static JDialog dialog(Component owner, String title, JComponent body, int width) {
        Window w = owner == null ? null : SwingUtilities.getWindowAncestor(owner);
        JDialog d = new JDialog(w, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        d.setComponentOrientation(RTL);
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(c(CARD));
        root.setBorder(new EmptyBorder(18, 22, 18, 22));
        root.setComponentOrientation(RTL);
        if (title != null && !title.isEmpty()) {
            Label t = text(title, 18, TXT, true);
            t.setBorder(new EmptyBorder(0, 0, 10, 0));
            root.add(t, BorderLayout.NORTH);
        }
        root.add(body, BorderLayout.CENTER);
        d.setContentPane(root);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.pack();
        d.setSize(Math.max(width, d.getWidth()), d.getHeight());
        d.setLocationRelativeTo(w);
        return d;
    }

    /** Buttons for the bottom of a dialog, from the right. */
    static JPanel buttons(Component... b) {
        JPanel p = line(10, b);
        p.setBorder(new EmptyBorder(16, -10, 0, -10));
        return p;
    }

    // ================================================================== time

    static String ago(long t) {
        if (t <= 0) return "لم يُصنع فيديو بعد";
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "آخر فيديو: الآن";
        if (m < 60) return "آخر فيديو: منذ " + m + " دقيقة";
        long h = m / 60;
        if (h < 24) return "آخر فيديو: منذ " + h + (h <= 10 && h > 2 ? " ساعات" : " ساعة");
        long d = h / 24;
        if (d == 1) return "آخر فيديو: أمس";
        if (d == 2) return "آخر فيديو: منذ يومين";
        if (d < 11) return "آخر فيديو: منذ " + d + " أيام";
        return "آخر فيديو: منذ " + d + " يومًا";
    }
}
