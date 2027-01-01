package app.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.List;

/** Studio's auto mode for Quotes: a famous writer's quote, their photo, your saved look and layout, the video. */
final class QuoteAuto {
    private QuoteAuto() {}

    static String[] make(Context c, String lang) throws Exception {
        HashSet<String> seen = new HashSet<>();
        JSONArray h;
        try { h = new JSONArray(Prefs.s(c, "q_hist", "[]")); } catch (Exception e) { h = new JSONArray(); }
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o != null && o.optJSONObject("q") != null) seen.add(QuoteSource.norm(o.optJSONObject("q").optString("t")));
        }
        List<QuoteSource.Quote> lib = QuoteSource.fromLibrary(c, lang, "writers", "", seen);
        if (lib.isEmpty()) lib = QuoteSource.fromLibrary(c, lang, "", "", seen);
        if (lib.isEmpty() && !Prefs.key(c, "quotes").isEmpty()) lib = QuoteSource.fromGemini(c, lang, "writers", "", seen);
        if (lib.isEmpty()) throw new Exception("مكتبة الاقتباسات خلصت — جدّدها من قسم الاقتباسات.");
        QuoteSource.Quote q = lib.get(0);

        QuoteRenderer.Look look = new QuoteRenderer.Look();
        look.text = q.text; look.person = q.person; look.source = q.source; look.lang = q.lang;
        look.handle = Prefs.s(c, "q_handle", "");
        try { look.style = Integer.parseInt(Prefs.s(c, "q_style", "0")); } catch (Exception e) { look.style = 0; }
        try { look.card = Integer.parseInt(Prefs.s(c, "q_card", "0")); } catch (Exception e) { look.card = 0; }
        try { look.scene = Integer.parseInt(Prefs.s(c, "q_scene", "0")); } catch (Exception e) { look.scene = 0; }
        try { look.cardPos = Float.parseFloat(Prefs.s(c, "q_cardPos", "0.78")); } catch (Exception e) { look.cardPos = 0.78f; }
        try { look.cardX = Float.parseFloat(Prefs.s(c, "q_cardX", "0.5")); } catch (Exception e) { look.cardX = 0.5f; }
        try { look.reveal = Integer.parseInt(Prefs.s(c, "q_reveal", "2")); } catch (Exception e) { look.reveal = 2; }
        try { look.cardColor = Integer.parseInt(Prefs.s(c, "q_cardColor", "0")); } catch (Exception e) { look.cardColor = 0; }
        try { look.cardAlpha = Integer.parseInt(Prefs.s(c, "q_cardAlpha", "100")); } catch (Exception e) { look.cardAlpha = 100; }
        look.font = -1;
        look.bw = Prefs.s(c, "q_bw", "0").equals("1");
        look.lay = Layout.load(c, "quotes");

        // the author's photo: one kept in the app first, else the first portrait found online
        String credit = "";
        Bitmap photo = null;
        if (look.style != 5) {
            List<Photos.Photo> saved = AuthorPhotos.saved(c, q);
            try {
                if (!saved.isEmpty()) { photo = Photos.loadLocal(c, saved.get(0).local, 2400); credit = saved.get(0).credit; }
                else {
                    for (Photos.Photo p : Photos.forQuote(q)) {
                        if (!p.person) continue;
                        photo = Photos.load(c, p.full, 2400);
                        credit = p.credit;
                        AuthorPhotos.remember(c, q, p);
                        break;
                    }
                }
            } catch (Exception ignored) { }
            if (photo != null) { float[] f = Photos.focus(photo); look.photo = photo; look.fx = f[0]; look.fy = f[1]; }
        } else if (!StockVideo.key(c).isEmpty()) {   // a real filmed scene when there's a Pexels key
            try {
                List<StockVideo.Clip> cl = StockVideo.search(c, StockVideo.SCENE_QUERY[look.scene], 1);
                if (!cl.isEmpty()) {
                    look.clip = StockVideo.download(c, cl.get(0), null);
                    credit = "Video: " + (cl.get(0).user.isEmpty() ? "Pexels" : cl.get(0).user + " on Pexels");
                }
            } catch (Exception ignored) { }
        }

        Uri u = QuoteVideo.make(c, look, null);
        if (photo != null) photo.recycle();
        String title = QuoteSource.title(q);
        String desc = QuoteSource.description(q) + (credit.isEmpty() ? "" : "\n\n" + (look.style == 5 ? credit : "Photo: " + credit));
        Prefs.setLast(c, "quotes", System.currentTimeMillis());
        try {
            JSONArray out = new JSONArray();
            out.put(new JSONObject().put("q", q.json()).put("u", u.toString()).put("time", System.currentTimeMillis())
                    .put("title", title).put("desc", desc));
            for (int i = 0; i < h.length() && out.length() < 30; i++) out.put(h.get(i));
            Prefs.put(c, "q_hist", out.toString());
        } catch (Exception ignored) { }
        return new String[]{u.toString(), title, desc};
    }
}
