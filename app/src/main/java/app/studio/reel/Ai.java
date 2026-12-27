package app.studio.reel;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Writes the script with Gemini. Google Search is switched on, so events, scores and dates come from
 * current sources instead of the model's memory. Also returns the YouTube title/description and safety flags.
 */
final class Ai {
    private Ai() {}

    static void write(Context c, Project p) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings first.");
        String model = Prefs.s(c, Prefs.GEM_TEXT_MODEL);

        boolean ar = p.lang.equals("ar");
        int words, scenesMin, scenesMax;
        switch (p.length) {
            case "short": words = ar ? 65 : 80; scenesMin = 5; scenesMax = 6; break;
            case "long": words = ar ? 135 : 160; scenesMin = 9; scenesMax = 11; break;
            default: words = ar ? 95 : 115; scenesMin = 7; scenesMax = 8;
        }

        String today = LocalDate.now().toString();
        StringBuilder pr = new StringBuilder();
        pr.append("You write voice-over scripts for YouTube Shorts (vertical videos). Today's date is ").append(today).append(".\n");
        pr.append("TOPIC given by the user (an event, headline or title): \"").append(p.topic.replace("\"", "'")).append("\"\n");
        pr.append("VIDEO TYPE: ").append(typeHint(p.type)).append("\n");
        pr.append("LANGUAGE of the script: ").append(ar
                ? "Arabic (clear, simple Modern Standard Arabic that sounds natural when spoken)."
                : "English (clear, natural spoken English).").append("\n\n");

        pr.append("FIRST use Google Search to find out what actually happened. Use only facts that current sources confirm: "
                + "exact dates, names, places, scores and numbers must be right. If an important detail is uncertain, leave it out "
                + "or say that it is reported/unconfirmed. Never invent facts, quotes or statistics. Do not repeat rumours as facts. "
                + "If the topic is recent news, say what is known as of today and do not predict. If you cannot find reliable sources "
                + "for the topic at all, still write the best accurate general script and set \"verified\" to false.\n\n");

        pr.append("SCRIPT RULES:\n");
        pr.append("- About ").append(words).append(" spoken words in total, split into ").append(scenesMin).append(" to ")
          .append(scenesMax).append(" scenes. Each scene is one idea in 1 or 2 short sentences (about 9 to 16 words).\n");
        pr.append("- Scene 1 is the hook: start straight with the most striking true fact, or a sharp question. "
                + "No greeting, no \"welcome\", no \"today we will talk about\", no channel name, no intro.\n");
        pr.append("- The last scene is a strong closing thought or conclusion. Never say \"like\", \"subscribe\" or \"follow\".\n");
        pr.append("- Write to be heard: short sentences, concrete details, a natural flow from scene to scene.\n");
        pr.append("- Be respectful about tragedies, war and death: no graphic detail, no blaming a group, no hate, no jokes about victims. "
                + "Politics: only facts, balanced. No medical, legal or financial advice. Do not defame real people.\n\n");

        pr.append("Return ONLY one JSON object (no markdown, no comments) with exactly these keys:\n");
        pr.append("\"label\": a very short topic label for the top of the video, at most 4 words, in the script language.\n");
        pr.append("\"scenes\": an array of objects {\"text\", \"voice\", \"big\", \"image\"}:\n");
        pr.append("   \"text\": the narration of the scene, exactly as it will be shown as captions and spoken");
        if (ar) pr.append(" (no tashkeel except where it avoids confusion)");
        pr.append(".\n");
        if (ar) {
            pr.append("   \"voice\": the same words as \"text\" in the same order, with complete and correct tashkeel on every word so a reciter "
                    + "reads it perfectly; numbers may be written as words here. Do not add or drop words.\n");
        } else {
            pr.append("   \"voice\": always an empty string \"\".\n");
        }
        pr.append("   \"big\": an optional key word shown huge on screen during that scene (a year, a score such as 3-1, a number, a place or a name), "
                + "at most 3 words and 20 characters, and it must appear in \"text\"; use \"\" for most scenes (only about one scene in two or three).\n");
        pr.append("   \"image\": 2 to 4 English words to search a free-licence photo library for this scene: a concrete, real, widely "
                + "photographed subject (a place, landmark, building, object, animal, artwork, a historical figure's portrait, a type of event). "
                + "Never a living person. Use \"\" for abstract scenes, very recent news and sports matches, where free photos do not exist; "
                + "give an image for about half of the scenes.\n");
        if (p.map) mapRules(pr, ar);
        pr.append("\"title\": the YouTube Shorts title in the script language, at most 70 characters, accurate and not clickbait or misleading.\n");
        pr.append("\"description\": 2 or 3 short lines in the script language about what the video covers. No links.\n");
        pr.append("\"hashtags\": 3 to 5 relevant hashtags in the script language, without the # sign and without spaces (use _).\n");
        pr.append("\"ad_safe\": false only if the content has explicit sexual content, profanity, graphic gore or violence, hateful attacks on a "
                + "group, or is dangerous or misleading; sober coverage of news, history, war, disasters and sport is ad-safe (true).\n");
        pr.append("\"ad_issue\": a short reason in the script language if ad_safe is false, otherwise \"\".\n");
        pr.append("\"sensitive\": a short note in English if the topic is a tragedy, death, disaster, war or a hot political issue "
                + "(advertisers may limit ads on it), otherwise \"\".\n");
        pr.append("\"verified\": true if the main facts were confirmed by current sources you found, otherwise false.\n");
        pr.append("\"note\": in English, one short line about anything the person should double-check before uploading, or \"\".\n");

        JSONObject body = new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", pr.toString())))))
            .put("tools", new JSONArray().put(new JSONObject().put("google_search", new JSONObject())))
            .put("generationConfig", new JSONObject().put("temperature", 0.6));

        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);

        // if the chosen model is overloaded, fall back to other Gemini models
        LinkedHashSet<String> models = new LinkedHashSet<>();
        models.add(model);
        models.add("gemini-flash-latest");
        models.add("gemini-flash-lite-latest");
        models.add("gemini-pro-latest");
        String resp = null;
        Exception last = null;
        p.verified = true;
        for (String m : models) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent";
            try {
                try {
                    resp = new String(Net.post(url, h, body.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                } catch (Net.HttpError e) {
                    // this model may not support search: ask again without it
                    if (!(e.code == 400 || e.code == 429) || !body.has("tools")) throw e;
                    JSONObject noSearch = new JSONObject(body.toString());
                    noSearch.remove("tools");
                    resp = new String(Net.post(url, h, noSearch.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                    p.verified = false;
                }
                break;
            } catch (Net.HttpError e) {
                last = e;
                if (!(Net.busy(e) || e.code == 404)) throw e;
            }
        }
        if (resp == null) throw last;

        JSONObject r = new JSONObject(resp);
        JSONArray cands = r.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini returned no answer. Try again.");
        JSONObject cand = cands.getJSONObject(0);
        JSONObject content = cand.optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) throw new Exception("Gemini returned no script. Try rewording the topic.");
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.optBoolean("thought", false)) continue;
            txt.append(part.optString("text", ""));
        }
        String t = txt.toString();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("The script could not be read. Try again.");
        JSONObject j = new JSONObject(t.substring(a, b + 1));

        boolean searched = p.verified;   // false already if search had to be skipped
        apply(p, j);
        if (p.map) {
            List<MapShot.Place> all = new ArrayList<>();
            for (Project.Scene s : p.scenes) { all.addAll(s.map.places); all.addAll(s.map.route); }
            try {
                List<String> doubt = MapGeo.verify(all);
                if (!doubt.isEmpty()) p.note = (p.note.isEmpty() ? "" : p.note + " ") + "Check these places on the map previews: " + String.join(", ", doubt) + ".";
            } catch (Exception ignored) { }   // Wikipedia not reachable: the writer's own coordinates are used
        }
        List<String> src = sources(cand);
        p.sources = src;
        if (src.isEmpty()) p.verified = false;
        if (!searched) p.verified = false;
    }

    /** What the script writer has to add for a map video: where the camera goes in each scene and what lights up. */
    private static void mapRules(StringBuilder pr, boolean ar) {
        pr.append("THIS IS A MAP VIDEO: every scene is shown on one satellite map of the world, with no photos. Tell the story through places: "
                + "each scene must be about somewhere, and what the text says must be visible on the map at that moment. Vary the shots "
                + "(wide, then close). Ignore \"image\" (use \"\"). Every scene object also has the key \"map\":\n");
        pr.append("   \"map\": {\"zoom\", \"countries\", \"places\", \"route\", \"icon\", \"stat_label\", \"armies\"} where\n");
        pr.append("   \"zoom\": one of world, continent, country, region (about 400 km across), city (about 50 km), close (about 10 km: a canal, an island, a port). "
                + "region, city and close need at least one place;\n");
        pr.append("   \"countries\": ISO 3166-1 alpha-3 codes of the countries this scene is about, coloured on the map; the main one first, usually 1 to 4, [] if none "
                + "(for a historical state use today's countries that cover it, only if that is accurate);\n");
        pr.append("   \"places\": 0 to 4 objects {\"name\": a short name in ").append(ar ? "Arabic" : "English")
          .append(", \"wiki\": the exact title of its English Wikipedia article, \"lat\", \"lon\": exact decimal degrees} for cities, islands, straits, battle sites…;\n");
        pr.append("   \"route\": [] or, only when something travels (a ship, an army, a trade route, a flight, a migration), the points it passes in order as "
                + "{\"wiki\", \"lat\", \"lon\"}: 2 points for a flight; for a sea route 6 to 16 points that stay on the water and go around capes and through straits; for land follow the real way;\n");
        pr.append("   \"icon\": what moves along the route: \"ship\", \"plane\", \"car\" or \"\";\n");
        pr.append("   \"armies\": [] unless the scene is about a war, battle, siege, invasion or conquest; then 1 to 4 forces shown as little figures "
                + "on the map: {\"kind\", \"side\", \"label\", \"from\": {\"lat\", \"lon\"}, \"to\": {\"lat\", \"lon\"}} where kind fits the ERA: "
                + "before about 1850 use \"soldiers\" (spears and shields), \"archers\", \"cavalry\" (horses) or \"camels\"; after that use \"infantry\" (rifles), "
                + "\"tanks\" (from about 1916), \"planes\" (from about 1914) or \"ships\" (navies, any era). side is 0 or 1 (the two sides, always the same "
                + "number for the same side in every scene); label is 1 to 4 words in ").append(ar ? "Arabic" : "English")
          .append(" naming the force; from is where it starts in this scene and to where it goes (the same point if it holds its ground); "
                + "use real, accurate positions. Show the two sides facing each other when they meet;\n");
        pr.append("   \"stat_label\": if \"big\" is a number, 2 to 5 words in ").append(ar ? "Arabic" : "English")
          .append(" saying what it measures (written under it), otherwise \"\".\n");
        pr.append("   For map videos \"big\" should be a real number with its unit in about half of the scenes (e.g. \"").append(ar ? "193 كم" : "193 km").append("\"), using digits 0-9.\n");
    }

    // ------------------------------------------------------------------ ideas

    /** False when the last ideas request had to skip Google Search (quota), so the list may not be current. */

    /** Text of the first candidate (thought parts skipped), or "" when there is none. */
    private static String candidateText(String resp) {
        try {
            JSONArray cands = new JSONObject(resp).optJSONArray("candidates");
            if (cands == null || cands.length() == 0) return "";
            JSONObject content = cands.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts == null) return "";
            StringBuilder txt = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.getJSONObject(i);
                if (part.optBoolean("thought", false)) continue;
                txt.append(part.optString("text", ""));
            }
            return txt.toString();
        } catch (Exception e) { return ""; }
    }

    /** The answer contained no usable JSON: ask once more without search, in strict JSON mode. */
    private static String retryJson(String url, Map<String, String> h, JSONObject body) throws Exception {
        JSONObject b = new JSONObject(body.toString());
        b.remove("tools");
        b.getJSONObject("generationConfig").put("responseMimeType", "application/json").put("maxOutputTokens", 8192);
        String resp = new String(Net.post(url, h, b.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        return candidateText(resp);
    }


    /** Parses the JSON object inside the model's text; if the small model produced broken JSON, asks the stronger model once. */
    private static JSONObject parseObject(String t, String url, Map<String, String> h, JSONObject body) throws Exception {
        try {
            int a = t.indexOf('{'), b = t.lastIndexOf('}');
            return new JSONObject(t.substring(a, b + 1));
        } catch (Exception first) {
            String strong = url.replace("gemini-flash-lite-latest", "gemini-flash-latest");
            String t2 = retryJson(strong, h, body);
            int a = t2.indexOf('{'), b = t2.lastIndexOf('}');
            if (a < 0 || b <= a) throw first;
            return new JSONObject(t2.substring(a, b + 1));
        }
    }

    static volatile boolean lastIdeasSearched = false;

    static final class Idea {
        String topic = "", why = "", type = "auto";
        boolean hot;
    }

    /**
     * Finds topics people care about right now (Google Search) plus strong evergreen stories.
     * @param avoid topics that were already made or already shown, so every refresh brings new ones
     */
    static List<Idea> ideas(Context c, String lang, String type, List<String> avoid) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings first.");
        boolean ar = lang.equals("ar");

        StringBuilder pr = new StringBuilder();
        pr.append("Today's date is ").append(LocalDate.now()).append(". You help the creator of a YouTube Shorts channel find video topics "
                + "that people care about. The audience is ").append(ar ? "Arabic-speaking (the Arab world)" : "English-speaking (worldwide)").append(".\n");
        pr.append("Use Google Search to find (1) what people are talking about, searching for and watching in the last few days: news, sport, "
                + "science, tech, culture, and (2) strong evergreen stories: what happened on this day in history, surprising true stories, "
                + "big discoveries and mysteries.\n");
        pr.append("Return exactly 3 ideas: 2 current ones (\"hot\": true) and 1 evergreen one (\"hot\": false), as varied as possible.\n");
        if (!type.equals("auto") && !type.isEmpty())
            pr.append("Every idea must be of the type \"").append(type).append("\".\n");
        if (Prefs.s(c, Prefs.STYLE).equals("map"))
            pr.append("The videos are told on a world map, so every idea must be a story about places: geography, borders, routes, islands, straits, cities, rivers, or an event that moves across the map.\n");
        pr.append("Rules: each idea is one specific event or story that can be explained accurately in about 40 seconds and is confirmed by "
                + "reliable sources. No rumours or unconfirmed claims. Avoid graphic violence, sexual content, hate, and hot partisan politics "
                + "(advertisers limit ads there); sober news, history, sport, science and culture are fine. Do not repeat or closely rephrase "
                + "any of these topics:\n");
        int n = 0;
        for (String s : avoid) { if (n++ >= 40) break; pr.append("- ").append(s.replace("\n", " ")).append("\n"); }
        pr.append("\nReturn ONLY one JSON object (no markdown): {\"ideas\":[{\"topic\":..., \"why\":..., \"type\":..., \"hot\":...}]} where\n"
                + "\"topic\": a clear, specific title in ").append(ar ? "Arabic" : "English").append(", at most 80 characters, accurate and worth clicking;\n"
                + "\"why\": one short line in ").append(ar ? "Arabic" : "English").append(" (at most 90 characters) on why people care now;\n"
                + "\"type\": one of history, news, football, facts, story, philosophy;\n"
                + "\"hot\": true if it is current, false if evergreen.\n");

        JSONObject body = new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", pr.toString())))))
            .put("generationConfig", new JSONObject().put("temperature", 0.7).put("maxOutputTokens", 4096).put("responseMimeType", "application/json"));

        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        LinkedHashSet<String> models = new LinkedHashSet<>();
        models.add("gemini-flash-lite-latest");
        models.add("gemini-flash-latest");
        String resp = null;
        Exception last = null;
        lastIdeasSearched = false;
        for (String m : models) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent";
            try {
                try {
                    resp = new String(Net.post(url, h, body.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                } catch (Net.HttpError e) {
                    // search quota used up (or search unsupported): ask again without it
                    if (!(e.code == 400 || e.code == 429) || !body.has("tools")) throw e;
                    JSONObject noSearch = new JSONObject(body.toString());
                    noSearch.remove("tools");
                    resp = new String(Net.post(url, h, noSearch.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                    lastIdeasSearched = false;
                }
                break;
            } catch (Net.HttpError e) {
                last = e;
                if (!(Net.busy(e) || e.code == 404)) throw e;
            }
        }
        if (resp == null) throw last;
        String t = candidateText(resp);
        if (t.indexOf('{') < 0 || t.lastIndexOf('}') <= t.indexOf('{')) {
            try { t = retryJson("https://generativelanguage.googleapis.com/v1beta/models/" + models.iterator().next() + ":generateContent", h, body); lastIdeasSearched = false; }
            catch (Exception ignored) { }
        }
        if (false) {
        JSONArray cands = new JSONObject(resp).optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini returned no ideas. Try again.");
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) throw new Exception("Gemini returned no ideas. Try again.");
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.optBoolean("thought", false)) continue;
            txt.append(part.optString("text", ""));
        }
        t = txt.toString();
        }
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("The ideas could not be read. Gemini answered: "
                + (t.isEmpty() ? "(nothing)" : t.substring(0, Math.min(160, t.length()))));
        JSONArray arr = parseObject(t, "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent", h, body).optJSONArray("ideas");
        List<Idea> out = new ArrayList<>();
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Idea d = new Idea();
            d.topic = clean(o.optString("topic", ""));
            if (d.topic.isEmpty()) continue;
            d.why = clean(o.optString("why", ""));
            String ty = clean(o.optString("type", "")).toLowerCase();
            d.type = ty.equals("history") || ty.equals("news") || ty.equals("football") || ty.equals("facts") || ty.equals("story") || ty.equals("philosophy") ? ty : "auto";
            d.hot = o.optBoolean("hot", false);
            out.add(d);
        }
        if (out.isEmpty()) throw new Exception("Gemini returned no ideas. Try again.");
        return out;
    }


    // ------------------------------------------------------------------ quotes

    static final class QuoteCand {
        String quote = "", person = "", source = "", book = "", era = "", voice = "", title = "", portrait = "", theme = "";
        List<String> tags = new ArrayList<>();
        boolean verified = true, adSafe = true;
    }
    static volatile boolean lastQuotesSearched = false;

    /** Finds real, verified quotes by famous people (Google Search checks who actually said them). */
    static List<QuoteCand> quotes(Context c, String lang, String query, List<String> avoid) throws Exception {
        String key = Prefs.s(c, Prefs.GEM_KEY);
        if (key.isEmpty()) throw new Exception("Add your Gemini API key in Settings first.");
        boolean ar = lang.equals("ar");
        String L = ar ? "Arabic" : "English";
        StringBuilder pr = new StringBuilder();
        pr.append("Today's date is ").append(LocalDate.now()).append(". You help the creator of a YouTube Shorts channel of famous quotes. ")
          .append("The audience is ").append(ar ? "Arabic-speaking" : "English-speaking").append(".\n");
        if (query == null || query.trim().isEmpty())
            pr.append("Choose exactly 3 powerful, well-known quotes by DIFFERENT famous people (writers, scientists, leaders, philosophers, athletes, artists), varied in theme.\n");
        else
            pr.append("Find exactly 3 powerful quotes about or by: ").append(query.trim()).append(". If it is a person, all quotes are by that person.\n");
        pr.append("Every quote must be genuinely attributed: only use quotes you are certain this person really said or wrote, and prefer ")
          .append("quotes with a known source (book, speech, interview, year). Skip anything that is a commonly misattributed internet quote. ")
          .append("Each quote is written in ").append(L).append(" (if the original is in another language, use a well-known faithful translation) and is 6 to 30 words. ")
          .append("No hate, sexual content, graphic violence or hot partisan politics (advertisers limit ads there). Do not repeat these quotes:\n");
        int n = 0;
        for (String s : avoid) { if (n++ >= 40) break; pr.append("- ").append(s.replace("\n", " ")).append("\n"); }
        pr.append("\nReturn ONLY one JSON object (no markdown): {\"quotes\":[{\"quote\":..., \"person\":..., \"source\":..., \"book_title\":..., \"died_year\":..., \"verified\":..., \"ad_safe\":..., ")
          .append(ar ? "\"voice\":..., " : "")
          .append("\"title\":..., \"hashtags\":[...], \"portrait_query\":..., \"era_query\":..., \"theme_query\":...}]} where\n")
          .append("\"quote\": the quote in ").append(L).append(";\n")
          .append("\"person\": the person's name in ").append(L).append(";\n")
          .append("\"book_title\": the exact English title of the book if the quote comes from a book, otherwise \"\";\n")
          .append("\"source\": where it comes from (book, speech, year) in ").append(L).append(", or \"\" if unknown;\n")
          .append("\"died_year\": the year the person died, or null if alive;\n")
          .append("\"verified\": true only if search confirmed the attribution;\n")
          .append("\"ad_safe\": true if it is advertiser-friendly;\n");
        if (ar) pr.append("\"voice\": the same quote with FULL Arabic tashkeel (vowel marks) for the voice, with exactly the same words;\n");
        pr.append("\"title\": a YouTube Shorts title in ").append(L).append(", at most 70 characters, including the person's name;\n")
          .append("\"hashtags\": 3 to 5 hashtags without the # sign;\n")
          .append("\"portrait_query\": the person's name in English if they died before 1960 (their photo is then public domain), otherwise \"\";\n")
          .append("\"era_query\": 3 to 5 English words describing an old painting, sculpture or engraving of a man (or woman, if the speaker was a woman) from the speaker's era and culture, e.g. \"Roman marble bust philosopher\", \"19th century portrait painting man\", \"medieval Arabic scholar miniature\", \"Renaissance portrait painting old man\"; for a modern speaker use \"\";\n")
          .append("\"theme_query\": 2 to 4 English words describing a calm, beautiful photograph that matches the quote's mood (landscape, sky, sea, road, light), never people.\n");

        JSONObject body = new JSONObject()
            .put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", pr.toString())))))
            .put("generationConfig", new JSONObject().put("temperature", 0.7).put("maxOutputTokens", 4096).put("responseMimeType", "application/json"));
        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "application/json; charset=utf-8");
        h.put("x-goog-api-key", key);
        LinkedHashSet<String> models = new LinkedHashSet<>();
        models.add("gemini-flash-lite-latest");
        models.add("gemini-flash-latest");
        String resp = null;
        Exception last = null;
        lastQuotesSearched = false;
        for (String m : models) {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent";
            try {
                try {
                    resp = new String(Net.post(url, h, body.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                } catch (Net.HttpError e) {
                    if (!(e.code == 400 || e.code == 429) || !body.has("tools")) throw e;
                    JSONObject noSearch = new JSONObject(body.toString());
                    noSearch.remove("tools");
                    resp = new String(Net.post(url, h, noSearch.toString().getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
                    lastQuotesSearched = false;
                }
                break;
            } catch (Net.HttpError e) {
                last = e;
                if (!(Net.busy(e) || e.code == 404)) throw e;
            }
        }
        if (resp == null) throw last;
        String t = candidateText(resp);
        if (t.indexOf('{') < 0 || t.lastIndexOf('}') <= t.indexOf('{')) {
            try { t = retryJson("https://generativelanguage.googleapis.com/v1beta/models/" + models.iterator().next() + ":generateContent", h, body); lastQuotesSearched = false; }
            catch (Exception ignored) { }
        }
        if (false) {
        JSONArray cands = new JSONObject(resp).optJSONArray("candidates");
        if (cands == null || cands.length() == 0) throw new Exception("Gemini returned no quotes. Try again.");
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) throw new Exception("Gemini returned no quotes. Try again.");
        StringBuilder txt = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.optBoolean("thought", false)) continue;
            txt.append(part.optString("text", ""));
        }
        t = txt.toString();
        }
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Exception("The quotes could not be read. Gemini answered: "
                + (t.isEmpty() ? "(nothing)" : t.substring(0, Math.min(160, t.length()))));
        JSONArray arr = parseObject(t, "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent", h, body).optJSONArray("quotes");
        List<QuoteCand> out = new ArrayList<>();
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            QuoteCand q = new QuoteCand();
            q.quote = clean(o.optString("quote", ""));
            q.person = clean(o.optString("person", ""));
            if (q.quote.isEmpty() || q.person.isEmpty()) continue;
            q.source = clean(o.optString("source", ""));
            q.book = clean(o.optString("book_title", ""));
            q.verified = o.optBoolean("verified", false) && lastQuotesSearched;
            q.adSafe = o.optBoolean("ad_safe", true);
            q.title = clean(o.optString("title", ""));
            if (q.title.length() > 100) q.title = q.title.substring(0, 100);
            String v = clean(o.optString("voice", ""));
            q.voice = ar && !v.isEmpty() && Project.sameWords(q.quote, v) ? v : "";
            JSONArray ht = o.optJSONArray("hashtags");
            if (ht != null) for (int k = 0; k < ht.length() && q.tags.size() < 5; k++) {
                String x = ht.optString(k, "").replace("#", "").trim().replaceAll("\\s+", "_");
                if (!x.isEmpty()) q.tags.add(x);
            }
            int died = o.optInt("died_year", 9999);
            q.portrait = died < 1960 ? clean(o.optString("portrait_query", "")) : "";
            q.theme = clean(o.optString("theme_query", ""));
            q.era = clean(o.optString("era_query", ""));
            out.add(q);
        }
        if (out.isEmpty()) throw new Exception("Gemini returned no quotes. Try again.");
        return out;
    }

    private static String typeHint(String type) {
        switch (type) {
            case "history": return "History: a clear story of a historical event, with exact dates, cause and effect, and why it still matters.";
            case "news": return "News: a neutral, just-the-facts recap of a current event. Attribute claims to who made them. No speculation.";
            case "football": return "Football (soccer): a match, season or player story with accurate scores, dates and competitions. No unverified transfer rumours.";
            case "facts": return "Facts: surprising but verified facts about the topic, most interesting first.";
            case "philosophy": return "Philosophy: one clear idea or thought experiment from a philosopher or school (Greek, Islamic, modern…), explained simply with the philosopher's name, era and why it matters today. Present schools of thought neutrally; never take a side on religion or partisan politics.";
            case "story": return "Explainer: a short, clear story that explains the topic to a curious beginner.";
            default: return "Auto: choose the form that fits the topic best (history, news, sport, facts or explainer).";
        }
    }

    /** Domain names of the pages Google Search used (Gemini's grounding metadata). */
    private static List<String> sources(JSONObject cand) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        JSONObject gm = cand.optJSONObject("groundingMetadata");
        JSONArray chunks = gm == null ? null : gm.optJSONArray("groundingChunks");
        if (chunks != null) for (int i = 0; i < chunks.length() && out.size() < 4; i++) {
            JSONObject web = chunks.optJSONObject(i) == null ? null : chunks.optJSONObject(i).optJSONObject("web");
            if (web == null) continue;
            String title = web.optString("title", "").trim();
            if (title.isEmpty() || title.length() > 60) continue;
            out.add(title);
        }
        return new ArrayList<>(out);
    }

    static void apply(Project p, JSONObject j) {
        p.label = clean(j.optString("label", ""));
        if (p.label.length() > 40) p.label = p.label.substring(0, 40);
        p.scenes = new ArrayList<>();
        JSONArray sc = j.optJSONArray("scenes");
        if (sc != null) for (int i = 0; i < sc.length(); i++) {
            JSONObject s = sc.optJSONObject(i);
            if (s == null) continue;
            String text = clean(s.optString("text", ""));
            if (text.isEmpty()) continue;
            String voice = clean(s.optString("voice", ""));
            if (p.lang.equals("ar") && !voice.isEmpty() && !Project.sameWords(text, voice)) voice = "";   // keep captions and voice in step
            if (!p.lang.equals("ar")) voice = "";
            String big = clean(s.optString("big", ""));
            if (big.length() > 22) big = "";
            Project.Scene ns = new Project.Scene(text, voice, big);
            String iq = clean(s.optString("image", ""));
            ns.imageQuery = p.map || iq.length() > 60 ? "" : iq;
            if (p.map) ns.map = MapShot.fromJson(s.optJSONObject("map"));
            p.scenes.add(ns);
        }
        if (p.scenes.size() < 2) throw new IllegalStateException("The script came back too short. Try again.");
        p.title = clean(j.optString("title", ""));
        if (p.title.length() > 100) p.title = p.title.substring(0, 100);
        p.description = clean(j.optString("description", ""));
        List<String> tags = new ArrayList<>();
        JSONArray ht = j.optJSONArray("hashtags");
        if (ht != null) for (int i = 0; i < ht.length() && tags.size() < 5; i++) {
            String x = ht.optString(i, "").replace("#", "").trim().replaceAll("\\s+", "_");
            if (!x.isEmpty()) tags.add(x);
        }
        p.tags = tags;
        p.adSafe = j.optBoolean("ad_safe", true);
        p.adIssue = clean(j.optString("ad_issue", ""));
        p.sensitive = clean(j.optString("sensitive", ""));
        p.verified = j.optBoolean("verified", true);
        p.note = clean(j.optString("note", ""));
        p.checked = true;
    }

    private static String clean(String s) {
        if (s == null || s.equals("null")) return "";
        return s.trim();
    }
}
