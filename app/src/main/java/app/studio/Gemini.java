package app.studio;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** One small Gemini call with the section's own key: the cheapest model first, a stronger one only if it is busy or missing. */
final class Gemini {
    private static final String[] MODELS = {"gemini-flash-lite-latest", "gemini-flash-latest"};

    private Gemini() {}

    static String call(Context c, String section, JSONObject body) throws Exception {
        String key = Prefs.key(c, section);
        if (key.isEmpty()) throw new Exception("حط مفتاح Gemini للقسم ده الأول (الشاشة الرئيسية ← مفاتيح API).");
        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        Exception last = null;
        for (String m : MODELS) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent";
            try {
                byte[] r;
                try {
                    r = Net.post(url, h, body.toString().getBytes(StandardCharsets.UTF_8));
                } catch (Net.HttpError e) {
                    // a model that doesn't take the "no thinking" setting: ask again without it
                    JSONObject g = body.optJSONObject("generationConfig");
                    if (e.code != 400 || g == null || !g.has("thinkingConfig")) throw e;
                    JSONObject b2 = new JSONObject(body.toString());
                    b2.getJSONObject("generationConfig").remove("thinkingConfig");
                    r = Net.post(url, h, b2.toString().getBytes(StandardCharsets.UTF_8));
                }
                return text(new String(r, StandardCharsets.UTF_8));
            } catch (Net.HttpError e) {
                last = e;
                if (e.code == 400 || e.code == 403) throw new Exception("المفتاح مرفوض: " + e.getMessage());
                if (!(Net.busy(e) || e.code == 404)) throw e;
            }
        }
        if (last != null && last instanceof Net.HttpError && ((Net.HttpError) last).code == 429)
            throw new Exception("حصة المفتاح خلصت النهارده. استخدم المكتبة الجاهزة أو استنى بكرة.");
        throw last == null ? new Exception("Gemini مش متاح دلوقتي.") : last;
    }

    private static String text(String resp) throws Exception {
        JSONArray cands = new JSONObject(resp).optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini مردّش بحاجة.");
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) throw new Exception("Gemini مردّش بحاجة.");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.getJSONObject(i);
            if (!p.optBoolean("thought", false)) sb.append(p.optString("text", ""));
        }
        return sb.toString();
    }
}
