package app.studio.desktop;

import com.formdev.flatlaf.FlatDarkLaf;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Studio for Windows: one window; the first screen has a tile per section, like the phone app. */
public final class Main {
    /** One screen of the app. */
    interface Screen {
        JComponent view();
        /** Back pressed: true = the screen handled it itself (e.g. went from design back to the list). */
        default boolean back() { return false; }
        default void shown() { }
        default void hidden() { }
    }

    static JFrame frame;
    private static JPanel holder;
    private static final Deque<Screen> stack = new ArrayDeque<>();

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--selftest")) { System.exit(selfTest()); return; }
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("flatlaf.menuBarEmbedded", "true");
        SwingUtilities.invokeLater(Main::start);
    }

    /** Used by the build: the fonts are there, every look draws, and FFmpeg makes a real MP4. 0 = all good. */
    static int selfTest() {
        try {
            for (String f : new String[]{"fonts-static/Cairo-700.ttf", "fonts/Amiri-Bold.ttf", "quotes_ar.json", "quotes_en.json", "quotes_writers.json"})
                Res.open(f).close();
            System.out.println("ffmpeg: " + Ffmpeg.exe());
            QuoteRenderer.Look k = new QuoteRenderer.Look();
            k.text = "الحياة قصيرة جدًا لكي نضيعها في الندم.";
            k.person = "أوسكار وايلد";
            k.handle = "STUDIO";
            for (int s = 0; s < 6; s++) {
                k.style = s;
                QuoteRenderer r = new QuoteRenderer(k, 540, 960);
                BufferedImage b = new BufferedImage(540, 960, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = b.createGraphics();
                r.draw(g, 1000f);
                g.dispose();
                r.release();
            }
            k.style = 0;
            k.seconds = 2;
            java.io.File v = QuoteVideo.make(k, null);
            float d = Ffmpeg.duration(v);
            System.out.println("video: " + v + " " + v.length() + " bytes, " + d + " s");
            v.delete();
            if (d < 1.5f) throw new Exception("the video is too short");
            System.out.println("self-test OK");
            return 0;
        } catch (Throwable e) {
            e.printStackTrace();
            return 1;
        }
    }

    private static void start() {
        FlatDarkLaf.setup();
        UIManager.put("defaultFont", Ui.font(false, 14));
        UIManager.put("Panel.background", Ui.c(Ui.BG));
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.thumb", Ui.c(0xFF34343F));
        UIManager.put("ScrollBar.track", Ui.c(Ui.BG));
        UIManager.put("ScrollPane.smoothScrolling", true);
        UIManager.put("Slider.thumbColor", Ui.c(Ui.GOLD));
        UIManager.put("Slider.trackValueColor", Ui.c(Ui.GOLD));
        UIManager.put("Slider.trackColor", Ui.c(Ui.LINE));
        UIManager.put("Slider.focusedColor", Ui.c(0x00000000));
        UIManager.put("ProgressBar.foreground", Ui.c(Ui.GOLD));
        UIManager.put("ProgressBar.background", Ui.c(Ui.LINE));
        UIManager.put("ProgressBar.arc", 999);
        UIManager.put("TitlePane.background", Ui.c(Ui.BG));
        UIManager.put("TitlePane.inactiveBackground", Ui.c(Ui.BG));
        UIManager.put("RootPane.background", Ui.c(Ui.BG));
        UIManager.put("ToolTip.background", Ui.c(Ui.CARD2));

        frame = new JFrame("Studio");
        frame.setIconImages(icons());
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { quit(); }
        });
        holder = new JPanel(new BorderLayout());
        holder.setBackground(Ui.c(Ui.BG));
        holder.setComponentOrientation(Ui.RTL);
        frame.setContentPane(holder);
        frame.setMinimumSize(new Dimension(980, 680));
        int w = (int) Store.l("win_w", 1320), h = (int) Store.l("win_h", 880);
        frame.setSize(w, h);
        frame.setLocationRelativeTo(null);
        if (Store.l("win_max", 0) == 1) frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        holder.registerKeyboardAction(e -> back(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        holder.registerKeyboardAction(e -> back(), KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, java.awt.event.InputEvent.ALT_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);
        open(new HubScreen());
        frame.setVisible(true);
    }

    private static void quit() {
        boolean max = (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) != 0;
        Store.putLong("win_max", max ? 1 : 0);
        if (!max) { Store.putLong("win_w", frame.getWidth()); Store.putLong("win_h", frame.getHeight()); }
        for (Screen s : stack) s.hidden();
        frame.dispose();
        System.exit(0);
    }

    static void open(Screen s) {
        Screen cur = stack.peek();
        if (cur != null) cur.hidden();
        stack.push(s);
        show(s);
    }

    /** Back: the screen first, then the previous screen. */
    static void back() {
        Screen cur = stack.peek();
        if (cur == null) return;
        if (cur.back()) return;
        if (stack.size() <= 1) return;
        stack.pop().hidden();
        show(stack.peek());
    }

    private static void show(Screen s) {
        holder.removeAll();
        holder.add(s.view(), BorderLayout.CENTER);
        holder.revalidate();
        holder.repaint();
        s.shown();
    }

    /** Swaps the content of the current screen (when a screen rebuilds itself). */
    static void refreshView() {
        Screen s = stack.peek();
        if (s != null) show(s);
    }

    /** The app's icon at several sizes. */
    static List<Image> icons() {
        List<Image> out = new ArrayList<>();
        for (int sz : new int[]{16, 24, 32, 48, 64, 128, 256}) out.add(icon(sz));
        return out;
    }

    /** The same icon as the phone app: a gold play button in a ring, with one dot per section. */
    static BufferedImage icon(int sz) {
        BufferedImage b = Gfx.image(sz, sz);
        Graphics2D g = Gfx.g(b);
        g.setClip(new RoundRectangle2D.Float(0, 0, sz, sz, sz * 0.44f, sz * 0.44f));
        // the phone icon is drawn on 108 units and shows its middle 72: the same here
        float k = sz / 72f;
        g.scale(k, k);
        g.translate(-18, -18);
        g.setPaint(Scene.lin(0, 0, 108, 108, new int[]{0xFF3B2B66, 0xFF1C1630, 0xFF0D0B14}, new float[]{0, 0.55f, 1}));
        g.fill(new java.awt.geom.Rectangle2D.Float(0, 0, 108, 108));
        g.setPaint(Scene.rad(54, 54, 40, 0x59E8B86D, 0x00E8B86D));
        g.fill(new java.awt.geom.Ellipse2D.Float(14, 14, 80, 80));
        g.setColor(Gfx.c(0x29FFFFFF));
        g.setStroke(new java.awt.BasicStroke(2));
        g.draw(new java.awt.geom.Ellipse2D.Float(27, 27, 54, 54));
        java.awt.geom.Path2D.Float p = new java.awt.geom.Path2D.Float();
        p.moveTo(47, 41); p.lineTo(47, 67); p.lineTo(69, 54); p.closePath();
        g.setPaint(Scene.lin(44, 38, 72, 70, 0xFFFBE3A6, 0xFFD99A45));
        g.setStroke(new java.awt.BasicStroke(7, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.fill(p);
        g.draw(p);
        int[] dots = {0xFFE8B86D, 0xFFFF7A6B, 0xFF63D69A, 0xFF8FB4FF};
        float[][] at = {{73.1f, 34.9f}, {34.9f, 34.9f}, {34.9f, 73.1f}, {73.1f, 73.1f}};
        for (int i = 0; i < 4; i++) {
            g.setColor(Gfx.c(dots[i]));
            g.fill(new java.awt.geom.Ellipse2D.Float(at[i][0] - 3.8f, at[i][1] - 3.8f, 7.6f, 7.6f));
        }
        g.dispose();
        return b;
    }
}
