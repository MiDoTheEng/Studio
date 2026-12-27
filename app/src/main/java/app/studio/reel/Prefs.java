package app.studio.reel;

import android.content.Context;
import android.content.SharedPreferences;

/** All settings live here. */
final class Prefs {
    static final String ENGINE = "engine";              // "gemini" or "azure"
    static final String GEM_KEY = "gemKey";
    static final String GEM_TTS_MODEL = "gemTtsModel";
    static final String GEM_TEXT_MODEL = "gemTextModel";
    static final String GEM_VOICE_AR = "gemVoiceAr";
    static final String GEM_VOICE_EN = "gemVoiceEn";
    static final String STYLE_AR = "styleAr";
    static final String STYLE_EN = "styleEn";
    static final String AZ_KEY = "azKey";
    static final String AZ_REGION = "azRegion";
    static final String AZ_VOICE_AR = "azVoiceAr";
    static final String AZ_VOICE_EN = "azVoiceEn";
    static final String HANDLE = "handle";
    static final String AMBIENCE = "ambience";          // "none", "wind", "drone"
    static final String LANG = "lang";                  // "ar" or "en": last used
    static final String TYPE = "type";                  // last used type
    static final String STYLE = "style";                // "map" = map videos, "" = photos and drawn backgrounds
    static final String MAP_SOUND = "mapSound";         // map videos: "phone", "mine" or "silent"; last used
    static final String MAP_FX = "mapFx";               // "1" = soft sound effects under the voice
    static final String DEV_VOICE = "devVoice_";        // + language: the phone voice the person picked
    static final String LENGTH = "length";              // last used length
    static final String DRAFT = "draft";                // last topic typed
    static final String HISTORY = "history";            // JSON array of made videos
    static final String MUSIC = "musicLib";              // JSON array: music tracks the person added from the device
    static final String SOUND_SITE = "soundSite";        // free-music website the person downloads tracks from (needs attribution)
    static final String PHOTOS = "photos";             // "1" = add free-licence photos
    static final String IDEAS = "ideas";                // cached list of video ideas (JSON)
    static final String RECIPES = "recipes";            // recent look signatures, to never repeat a look

    static final String DEF_GEM_TTS_MODEL = "gemini-3.8-flash-tts";
    static final String DEF_GEM_TEXT_MODEL = "gemini-flash-latest";
    static final String DEF_VOICE_AR = "Charon";
    static final String DEF_VOICE_EN = "Orus";
    static final String DEF_STYLE_AR =
            "Calm, clear Modern Standard Arabic narration for a short documentary video; confident, warm and engaging, "
          + "natural pace, no exaggerated drama. Pronounce every haraka exactly as written.";
    static final String DEF_STYLE_EN =
            "Clear, confident English narration for a short documentary video; warm, engaging and natural, "
          + "a steady pace with small pauses between sentences, no exaggerated drama.";
    static final String DEF_AZ_REGION = "uaenorth";
    static final String DEF_AZ_VOICE_AR = "ar-SA-HamedNeural";
    static final String DEF_AZ_VOICE_EN = "en-US-AndrewNeural";

    static final String[] GEMINI_VOICES = {
            "Charon", "Orus", "Algenib", "Iapetus", "Alnilam", "Rasalgethi", "Enceladus", "Fenrir",
            "Schedar", "Sadaltager", "Umbriel", "Zubenelgenubi", "Achird", "Algieba", "Gacrux",
            "Puck", "Kore", "Zephyr", "Leda", "Aoede", "Callirrhoe", "Autonoe", "Despina",
            "Erinome", "Laomedeia", "Achernar", "Pulcherrima", "Sadachbia", "Vindemiatrix", "Sulafat"};

    static final String[] AZURE_VOICES_AR = {
            "ar-SA-HamedNeural", "ar-SA-ZariyahNeural", "ar-EG-ShakirNeural", "ar-EG-SalmaNeural",
            "ar-AE-HamdanNeural", "ar-AE-FatimaNeural", "ar-JO-TaimNeural", "ar-JO-SanaNeural"};
    static final String[] AZURE_VOICES_EN = {
            "en-US-AndrewNeural", "en-US-GuyNeural", "en-US-BrianNeural", "en-GB-RyanNeural",
            "en-US-AriaNeural", "en-US-JennyNeural", "en-GB-SoniaNeural", "en-AU-WilliamNeural"};

    private Prefs() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("reel", Context.MODE_PRIVATE); }

    static String s(Context c, String k, String def) {
        // the Gemini key is kept by Studio, one per section (first screen → API keys)
        if (k.equals(GEM_KEY)) { String sk = app.studio.Prefs.key(c, "reel"); return sk.isEmpty() ? def : sk; }
        String v = p(c).getString(k, null);
        return v == null || v.trim().isEmpty() ? def : v;
    }

    static String s(Context c, String k) {
        switch (k) {
            case ENGINE: return s(c, k, "gemini");
            case GEM_TTS_MODEL: return s(c, k, DEF_GEM_TTS_MODEL);
            case GEM_TEXT_MODEL: return s(c, k, DEF_GEM_TEXT_MODEL);
            case GEM_VOICE_AR: return s(c, k, DEF_VOICE_AR);
            case GEM_VOICE_EN: return s(c, k, DEF_VOICE_EN);
            case STYLE_AR: return s(c, k, DEF_STYLE_AR);
            case STYLE_EN: return s(c, k, DEF_STYLE_EN);
            case AZ_REGION: return s(c, k, DEF_AZ_REGION);
            case AZ_VOICE_AR: return s(c, k, DEF_AZ_VOICE_AR);
            case AZ_VOICE_EN: return s(c, k, DEF_AZ_VOICE_EN);
            case AMBIENCE: return s(c, k, "music");
            case PHOTOS: return s(c, k, "1");
            case LANG: return s(c, k, "ar");
            case TYPE: return s(c, k, "auto");
            case MAP_SOUND: return s(c, k, "phone");
            case MAP_FX: return s(c, k, "1");
            case LENGTH: return s(c, k, "normal");
            default: return s(c, k, "");
        }
    }

    static void put(Context c, String k, String v) {
        if (k.equals(GEM_KEY)) { app.studio.Prefs.setKey(c, "reel", v); return; }
        p(c).edit().putString(k, v == null ? "" : v.trim()).apply(); }
}
