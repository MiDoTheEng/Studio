package app.studio.reel;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Forces on a war map, drawn like painted tabletop miniatures: each little figure stands on a round base with a
 * shadow, in its side's colour, and the group marches together from where it starts to where it goes, with a broad
 * arrow behind it (the way history maps show a campaign). Old wars: soldiers with spears and shields, archers,
 * cavalry, camels. Modern wars: riflemen, tanks (firing now and then), planes (flying above their own shadow), ships.
 */
final class Armies {
    private static final int[] FILL = {0xFFD8433A, 0xFF2E6FD8};
    private static final int[] DARK = {0xFF7A1C17, 0xFF173B7A};
    private static final int[] LIGHT = {0xFFFF9C8F, 0xFF9CC3FF};
    private static final int INK = 0xFF15171C, METAL = 0xFFD9DDE3, WOOD = 0xFF8A5A2B, SKIN = 0xFFE3B48C;

    private static final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
    static {
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeJoin(Paint.Join.ROUND);
        st.setStrokeCap(Paint.Cap.ROUND);
    }

    private Armies() {}

    /** march 0..1 = how far along it is; a = opacity; t = time (for walking and firing); n = which army in the scene. */
    static void draw(MapStage m, Canvas cv, MapShot.Army a, double march, float alpha, double t, int n) {
        if (alpha <= 0.01f) return;
        float x0 = m.sx(a.lon), y0 = m.sy(a.lat), x1 = m.sx(a.toLon), y1 = m.sy(a.toLat);
        if (Math.abs(x1 - x0) > 1500) x1 = x0;   // the far side of the globe: don't streak across the screen
        float u = (float) march;
        float hx = x0 + (x1 - x0) * u, hy = y0 + (y1 - y0) * u;
        boolean moving = a.moves() && Math.hypot(x1 - x0, y1 - y0) > 30;
        int side = a.side;
        boolean air = a.kind.equals("planes"), sea = a.kind.equals("ships");

        // the campaign arrow, drawn as far as the army has come
        if (moving && u > 0.02f) arrow(cv, x0, y0, hx, hy, side, alpha);

        // facing: the way it goes; holding ground, the two sides face each other
        float dx = x1 - x0, dy = y1 - y0;
        int face = moving ? (dx >= 0 ? 1 : -1) : (side == 0 ? 1 : -1);
        float heading = (float) Math.toDegrees(Math.atan2(dy, dx));
        if (!moving) heading = side == 0 ? 0 : 180;

        int count;
        float gap;
        switch (a.kind) {
            case "tanks": count = 3; gap = 78; break;
            case "planes": count = 3; gap = 70; break;
            case "ships": count = 3; gap = 74; break;
            case "cavalry": count = 5; gap = 56; break;
            case "camels": count = 4; gap = 60; break;
            default: count = 7; gap = 40;
        }
        // formation around the head point: rows across the direction of travel
        double ang = Math.toRadians(heading);
        float ax = (float) Math.cos(ang), ay = (float) Math.sin(ang);   // forward
        float bx = -ay, by = ax;                                          // across
        float[][] spots = new float[count][2];
        int perRow = count <= 3 ? count : (count + 1) / 2;
        for (int i = 0; i < count; i++) {
            int row = i / perRow, col = i % perRow;
            int inRow = row == 0 ? perRow : count - perRow;
            float across = (col - (inRow - 1) / 2f) * gap;
            float back = -row * gap * 0.72f - (row == 1 ? 0 : 0);
            if (air) { back = -Math.abs(col - (inRow - 1) / 2f) * gap * 0.8f; }   // planes fly in a V
            float jx = (float) Math.sin(i * 12.9898 + n) * 6, jy = (float) Math.cos(i * 78.233 + n) * 5;
            spots[i][0] = hx + bx * across + ax * back + jx;
            spots[i][1] = hy + by * across + ay * back + jy;
        }
        // draw from the top of the screen down, so nearer figures overlap farther ones
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) order[i] = i;
        java.util.Arrays.sort(order, (p, q) -> Float.compare(spots[p][1], spots[q][1]));

        for (int idx : order) {
            float x = spots[idx][0], y = spots[idx][1];
            float bob = moving && u < 0.999f && !air && !sea ? (float) Math.abs(Math.sin(t * 7 + idx * 1.7)) * 4 : 0;
            cv.save();
            cv.translate(x, y);
            if (air) plane(cv, heading, side, alpha, t, idx);
            else if (sea) ship(cv, heading, side, alpha, t, idx);
            else {
                base(cv, side, alpha, a.kind.equals("tanks") ? 44 : a.kind.equals("cavalry") || a.kind.equals("camels") ? 34 : 20);
                cv.translate(0, -bob);
                cv.scale(face, 1);
                switch (a.kind) {
                    case "archers": archer(cv, side, alpha); break;
                    case "cavalry": horse(cv, side, alpha, t, idx, moving && u < 0.999f, false); break;
                    case "camels": horse(cv, side, alpha, t, idx, moving && u < 0.999f, true); break;
                    case "infantry": rifleman(cv, side, alpha); break;
                    case "tanks": tank(cv, side, alpha, t, idx); break;
                    default: spearman(cv, side, alpha);
                }
            }
            cv.restore();
        }

        // the force's name over it
        if (!a.label.isEmpty()) {
            float top = hy;
            for (float[] s : spots) top = Math.min(top, s[1]);
            m.caption(cv, a.label, hx, top - (air ? 70 : 92), alpha);
        }
    }

    // ------------------------------------------------------------------ pieces

    private static void arrow(Canvas cv, float x0, float y0, float x1, float y1, int side, float a) {
        float len = (float) Math.hypot(x1 - x0, y1 - y0);
        if (len < 20) return;
        float ux = (x1 - x0) / len, uy = (y1 - y0) / len, nx = -uy, ny = ux;
        float w0 = 10, w1 = 26, head = 54, hw = 46;
        float bx = x1 - ux * head * 0.4f, by = y1 - uy * head * 0.4f;   // the tip sits just ahead of the army's middle
        float tx = x1 + ux * head * 0.6f, ty = y1 + uy * head * 0.6f;
        // a gentle bow, like hand-drawn campaign arrows
        float mx = (x0 + bx) / 2 + nx * len * 0.08f, my = (y0 + by) / 2 + ny * len * 0.08f;
        Path p = new Path();
        p.moveTo(x0 + nx * w0, y0 + ny * w0);
        p.quadTo(mx + nx * (w0 + w1) / 2, my + ny * (w0 + w1) / 2, bx + nx * w1, by + ny * w1);
        p.lineTo(bx + nx * hw, by + ny * hw);
        p.lineTo(tx, ty);
        p.lineTo(bx - nx * hw, by - ny * hw);
        p.lineTo(bx - nx * w1, by - ny * w1);
        p.quadTo(mx - nx * (w0 + w1) / 2, my - ny * (w0 + w1) / 2, x0 - nx * w0, y0 - ny * w0);
        p.close();
        f.setColor(FILL[side]);
        f.setAlpha((int) (150 * a));
        cv.drawPath(p, f);
        st.setColor(DARK[side]);
        st.setAlpha((int) (220 * a));
        st.setStrokeWidth(4);
        cv.drawPath(p, st);
    }

    /** The round painted base a miniature stands on, with its shadow. */
    private static void base(Canvas cv, int side, float a, float r) {
        f.setColor(0xFF000000);
        f.setAlpha((int) (90 * a));
        cv.drawOval(new RectF(-r - 3, -r * 0.32f + 5, r + 7, r * 0.32f + 9), f);
        f.setColor(DARK[side]);
        f.setAlpha((int) (255 * a));
        cv.drawOval(new RectF(-r, -r * 0.32f, r, r * 0.32f), f);
        f.setColor(FILL[side]);
        f.setAlpha((int) (255 * a));
        cv.drawOval(new RectF(-r, -r * 0.32f - 4, r, r * 0.32f - 4), f);
        st.setColor(INK);
        st.setAlpha((int) (200 * a));
        st.setStrokeWidth(2);
        cv.drawOval(new RectF(-r, -r * 0.32f - 4, r, r * 0.32f - 4), st);
    }

    private static void paint(Canvas cv, Path p, int col, float a) {
        f.setColor(col);
        f.setAlpha((int) (255 * a));
        cv.drawPath(p, f);
        st.setColor(INK);
        st.setAlpha((int) (235 * a));
        st.setStrokeWidth(2.6f);
        cv.drawPath(p, st);
    }

    private static void line(Canvas cv, float x0, float y0, float x1, float y1, int col, float w, float a) {
        st.setColor(INK);
        st.setAlpha((int) (235 * a));
        st.setStrokeWidth(w + 3);
        cv.drawLine(x0, y0, x1, y1, st);
        st.setColor(col);
        st.setAlpha((int) (255 * a));
        st.setStrokeWidth(w);
        cv.drawLine(x0, y0, x1, y1, st);
    }

    private static void circle(Canvas cv, float x, float y, float r, int col, float a) {
        f.setColor(col);
        f.setAlpha((int) (255 * a));
        cv.drawCircle(x, y, r, f);
        st.setColor(INK);
        st.setAlpha((int) (235 * a));
        st.setStrokeWidth(2.4f);
        cv.drawCircle(x, y, r, st);
    }

    /** Legs, body, head: a little standing figure facing right, feet at y = -4. */
    private static void body(Canvas cv, int side, float a, boolean helmetModern) {
        line(cv, -4, -6, -6, -24, DARK[side], 5, a);   // legs
        line(cv, 4, -6, 6, -24, DARK[side], 5, a);
        Path b = new Path();                          // tunic
        b.moveTo(-9, -22); b.lineTo(9, -22); b.lineTo(8, -44); b.lineTo(-8, -44); b.close();
        paint(cv, b, FILL[side], a);
        f.setColor(LIGHT[side]); f.setAlpha((int) (120 * a));
        cv.drawRect(-6, -42, -2, -25, f);             // a highlight: painted-miniature look
        circle(cv, 0, -51, 7, SKIN, a);               // head
        Path h = new Path();                          // helmet
        if (helmetModern) { h.addArc(new RectF(-9, -61, 9, -45), 180, 180); h.lineTo(-10, -52); h.close(); }
        else { h.addArc(new RectF(-8, -60, 8, -46), 180, 180); h.close(); h.moveTo(-2, -60); h.lineTo(0, -66); h.lineTo(2, -60); h.close(); }
        paint(cv, h, helmetModern ? 0xFF55603F : METAL, a);
    }

    private static void spearman(Canvas cv, int side, float a) {
        line(cv, -8, -10, 14, -84, WOOD, 3, a);                       // spear
        Path tip = new Path(); tip.moveTo(12, -82); tip.lineTo(18, -96); tip.lineTo(17, -80); tip.close();
        paint(cv, tip, METAL, a);
        body(cv, side, a, false);
        circle(cv, 10, -34, 12, DARK[side], a);                        // round shield in front
        circle(cv, 10, -34, 4, METAL, a);
    }

    private static void archer(Canvas cv, int side, float a) {
        body(cv, side, a, false);
        st.setColor(INK); st.setAlpha((int) (235 * a)); st.setStrokeWidth(4.5f);
        cv.drawArc(new RectF(4, -66, 22, -22), -80, 160, false, st);  // bow
        st.setColor(WOOD); st.setStrokeWidth(2.6f);
        cv.drawArc(new RectF(4, -66, 22, -22), -80, 160, false, st);
        line(cv, 7, -64, 7, -24, 0xFFEFEFEF, 1, a);                    // string
        line(cv, 2, -44, 26, -44, WOOD, 1.6f, a);                       // arrow
    }

    private static void rifleman(Canvas cv, int side, float a) {
        body(cv, side, a, true);
        line(cv, -6, -38, 26, -44, 0xFF3A3A3A, 3.5f, a);               // rifle held forward
        line(cv, -6, -38, 2, -40, WOOD, 4, a);
    }

    /** A horse (or a camel) with a rider; legs trot while it moves. */
    private static void horse(Canvas cv, int side, float a, double t, int i, boolean go, boolean camel) {
        float ph = go ? (float) Math.sin(t * 9 + i) * 7 : 0;
        int coat = camel ? 0xFFC9A06A : 0xFF6B4A2E;
        line(cv, -14, -8, -14 + ph, -26, coat, 5, a);                   // legs
        line(cv, -6, -8, -6 - ph, -26, coat, 5, a);
        line(cv, 10, -8, 10 - ph, -26, coat, 5, a);
        line(cv, 18, -8, 18 + ph, -26, coat, 5, a);
        Path b = new Path();
        if (camel) {
            b.moveTo(-22, -30); b.quadTo(-16, -40, -8, -40); b.quadTo(0, -58, 8, -40); b.quadTo(20, -40, 22, -30); b.close();
        } else b.addOval(new RectF(-24, -42, 24, -22), Path.Direction.CW);
        paint(cv, b, coat, a);
        Path neck = new Path();
        if (camel) { neck.moveTo(18, -34); neck.quadTo(34, -38, 32, -60); neck.lineTo(42, -60); neck.lineTo(40, -54); neck.lineTo(36, -54); neck.quadTo(38, -36, 22, -28); neck.close(); }
        else { neck.moveTo(16, -38); neck.lineTo(28, -60); neck.lineTo(40, -54); neck.lineTo(38, -48); neck.lineTo(30, -50); neck.lineTo(22, -30); neck.close(); }
        paint(cv, neck, coat, a);
        line(cv, -24, -36, -32, -24, 0xFF2A2018, 3, a);                // tail
        // rider
        Path r = new Path(); r.moveTo(-8, -40); r.lineTo(8, -40); r.lineTo(6, -64); r.lineTo(-6, -64); r.close();
        paint(cv, r, FILL[side], a);
        circle(cv, 0, -71, 7, SKIN, a);
        Path h = new Path(); h.addArc(new RectF(-8, -80, 8, -66), 180, 180); h.close();
        paint(cv, h, camel ? 0xFFF2EEE4 : METAL, a);
        line(cv, -10, -52, 34, -82, WOOD, 3, a);                        // lance / spear
        Path tip = new Path(); tip.moveTo(32, -80); tip.lineTo(42, -90); tip.lineTo(35, -78); tip.close();
        paint(cv, tip, METAL, a);
    }

    /** A tank seen from the side: tracks with wheels, hull, turret, gun; it fires now and then. */
    private static void tank(Canvas cv, int side, float a, double t, int i) {
        Path tr = new Path(); tr.addRoundRect(new RectF(-40, -18, 40, -2), 8, 8, Path.Direction.CW);
        paint(cv, tr, 0xFF2C2F33, a);
        for (int k = 0; k < 6; k++) circle(cv, -31 + k * 12.4f, -10, 4.5f, 0xFF6C7178, a);
        Path hull = new Path(); hull.moveTo(-42, -18); hull.lineTo(42, -18); hull.lineTo(34, -32); hull.lineTo(-38, -32); hull.close();
        paint(cv, hull, FILL[side], a);
        f.setColor(LIGHT[side]); f.setAlpha((int) (110 * a)); cv.drawRect(-34, -30, 30, -27, f);
        Path tur = new Path(); tur.moveTo(-18, -32); tur.lineTo(16, -32); tur.lineTo(12, -46); tur.lineTo(-14, -46); tur.close();
        paint(cv, tur, DARK[side], a);
        line(cv, 12, -40, 52, -42, 0xFF3A3D42, 4.5f, a);
        // a shot every couple of seconds: flash and a puff of smoke at the muzzle
        double c = (t * 0.55 + i * 0.37) % 1.0;
        if (c < 0.12) {
            float k = (float) (c / 0.12);
            f.setColor(0xFFFFD25A); f.setAlpha((int) (255 * a * (1 - k)));
            cv.drawCircle(58, -42, 8 + 10 * k, f);
            f.setColor(0xFFDDDDDD); f.setAlpha((int) (170 * a * (1 - k)));
            cv.drawCircle(66 + 14 * k, -46 - 6 * k, 6 + 14 * k, f);
        }
    }

    /** A plane from above, pointing where it flies, high over its own shadow. */
    private static void plane(Canvas cv, float heading, int side, float a, double t, int i) {
        float lift = (float) Math.sin(t * 2 + i) * 3;
        cv.save();
        cv.translate(16, 30);   // the shadow on the ground, down and to the side
        cv.rotate(heading);
        Path s = planePath();
        f.setColor(0xFF000000); f.setAlpha((int) (80 * a));
        cv.drawPath(s, f);
        cv.restore();
        cv.save();
        cv.translate(0, lift);
        cv.rotate(heading);
        Path p = planePath();
        paint(cv, p, FILL[side], a);
        f.setColor(LIGHT[side]); f.setAlpha((int) (140 * a));
        cv.drawRect(-26, -3, 30, 3, f);
        circle(cv, 18, 0, 4, 0xFF9AD4FF, a);   // cockpit
        cv.restore();
    }

    private static Path planePath() {
        Path b = new Path();
        b.moveTo(38, 0); b.lineTo(28, -5); b.lineTo(6, -5); b.lineTo(-8, -34); b.lineTo(-17, -34); b.lineTo(-9, -5); b.lineTo(-26, -5);
        b.lineTo(-33, -15); b.lineTo(-39, -15); b.lineTo(-35, 0); b.lineTo(-39, 15); b.lineTo(-33, 15); b.lineTo(-26, 5); b.lineTo(-9, 5);
        b.lineTo(-17, 34); b.lineTo(-8, 34); b.lineTo(6, 5); b.lineTo(28, 5); b.close();
        return b;
    }

    /** A warship from above, with a white wake behind it. */
    private static void ship(Canvas cv, float heading, int side, float a, double t, int i) {
        cv.rotate(heading);
        st.setColor(0xFFFFFFFF);
        for (int k = 1; k <= 3; k++) {
            st.setAlpha((int) (90 * a / k));
            st.setStrokeWidth(4);
            float w = (float) ((t * 30 + i * 7) % 12);
            cv.drawLine(-44 - k * 14 - w, -6 - k * 3, -44 - k * 8, -2, st);
            cv.drawLine(-44 - k * 14 - w, 6 + k * 3, -44 - k * 8, 2, st);
        }
        Path h = new Path();
        h.moveTo(46, 0); h.quadTo(30, -14, 6, -14); h.lineTo(-42, -11); h.lineTo(-42, 11); h.lineTo(6, 14); h.quadTo(30, 14, 46, 0); h.close();
        paint(cv, h, 0xFF8C939C, a);
        Path deck = new Path(); deck.addRoundRect(new RectF(-24, -7, 14, 7), 3, 3, Path.Direction.CW);
        paint(cv, deck, FILL[side], a);
        circle(cv, 24, 0, 5, DARK[side], a);
        line(cv, 24, 0, 38, 0, 0xFF3A3D42, 3, a);
        circle(cv, -32, 0, 4.5f, DARK[side], a);
    }
}
