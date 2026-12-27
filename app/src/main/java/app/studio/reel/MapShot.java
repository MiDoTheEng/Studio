package app.studio.reel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** What the map shows during one scene (map videos). */
final class MapShot {
    static final class Place {
        String name = "", wiki = "";
        double lat, lon;
        Place() {}
        Place(String n, double la, double lo) { name = n; lat = la; lon = lo; }
        Place copy() { Place p = new Place(name, lat, lon); p.wiki = wiki; return p; }
    }

    /** A force on the map (war videos): little figures that march from one point to another, with a big arrow. */
    static final class Army {
        static final String[] KINDS = {"soldiers", "archers", "cavalry", "camels", "infantry", "tanks", "planes", "ships"};
        String kind = "soldiers";   // soldiers/archers/cavalry/camels = old wars; infantry/tanks/planes/ships = modern
        int side;                   // 0 = red, 1 = blue (the two sides of the war)
        String label = "";          // short name: "جيش المسلمين", "German 6th Army"…
        double lat, lon, toLat, toLon;
        boolean moves() { return Math.abs(toLat - lat) + Math.abs(toLon - lon) > 1e-4; }
    }

    static final String[] ZOOMS = {"world", "continent", "country", "region", "city", "close"};

    List<String> countries = new ArrayList<>();   // three-letter codes, coloured on the map
    List<Place> places = new ArrayList<>();       // dots with names
    List<Place> route = new ArrayList<>();        // a moving line through these points
    String icon = "";                             // what moves along the route: ship, plane, car or ""
    String zoom = "country";
    String statLabel = "";                        // small line under the scene's big number
    List<Army> armies = new ArrayList<>();        // forces on the move (war videos)

    List<String> pending = new ArrayList<>();     // places the person typed that still have to be found

    boolean empty() { return countries.isEmpty() && places.isEmpty() && route.isEmpty() && armies.isEmpty(); }

    /** One step closer (+1) or wider (-1). */
    void step(int d) {
        int i = 2;
        for (int k = 0; k < ZOOMS.length; k++) if (ZOOMS[k].equals(zoom)) i = k;
        zoom = ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, i + d))];
    }

    private static boolean ok(double lat, double lon) {
        return !Double.isNaN(lat) && !Double.isNaN(lon) && Math.abs(lat) <= 84 && Math.abs(lon) <= 180;
    }

    private static JSONArray put(List<Place> l) throws Exception {
        JSONArray a = new JSONArray();
        for (Place p : l) a.put(new JSONObject().put("name", p.name).put("wiki", p.wiki).put("lat", p.lat).put("lon", p.lon));
        return a;
    }

    private static List<Place> places(JSONArray a, int max) {
        List<Place> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length() && out.size() < max; i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            double la = o.optDouble("lat", Double.NaN), lo = o.optDouble("lon", Double.NaN);
            if (!ok(la, lo)) continue;
            String n = o.isNull("name") ? "" : o.optString("name", "").trim();
            Place p = new Place(n.length() > 40 ? n.substring(0, 40) : n, la, lo);
            p.wiki = o.isNull("wiki") ? "" : o.optString("wiki", "").trim();
            out.add(p);
        }
        return out;
    }

    JSONObject toJson() throws Exception {
        JSONArray ar = new JSONArray();
        for (Army a : armies)
            ar.put(new JSONObject().put("kind", a.kind).put("side", a.side).put("label", a.label)
                    .put("from", new JSONObject().put("lat", a.lat).put("lon", a.lon))
                    .put("to", new JSONObject().put("lat", a.toLat).put("lon", a.toLon)));
        return new JSONObject().put("countries", new JSONArray(countries)).put("places", put(places)).put("route", put(route))
                .put("icon", icon).put("zoom", zoom).put("stat_label", statLabel).put("pending", new JSONArray(pending))
                .put("armies", ar);
    }

    /** Reads the script writer's answer or a saved project; anything malformed is simply left out. */
    static MapShot fromJson(JSONObject j) {
        MapShot m = new MapShot();
        if (j == null) return m;
        JSONArray c = j.optJSONArray("countries");
        if (c != null) for (int i = 0; i < c.length() && m.countries.size() < 40; i++) {
            String a = c.optString(i, "").trim().toUpperCase(java.util.Locale.US);
            if (a.matches("[A-Z]{3}") && !m.countries.contains(a)) m.countries.add(a);
        }
        m.places = places(j.optJSONArray("places"), 5);
        m.route = places(j.optJSONArray("route"), 24);
        if (m.route.size() < 2) m.route.clear();
        String ic = j.optString("icon", "");
        m.icon = ic.equals("ship") || ic.equals("plane") || ic.equals("car") ? ic : "";
        String z = j.optString("zoom", "country");
        for (String k : ZOOMS) if (k.equals(z)) m.zoom = z;
        m.statLabel = j.isNull("stat_label") ? "" : j.optString("stat_label", "").trim();
        if (m.statLabel.length() > 48) m.statLabel = "";
        JSONArray ar = j.optJSONArray("armies");
        if (ar != null) for (int i = 0; i < ar.length() && m.armies.size() < 4; i++) {
            JSONObject o = ar.optJSONObject(i);
            if (o == null) continue;
            JSONObject f = o.optJSONObject("from"), t = o.optJSONObject("to");
            if (f == null) continue;
            Army a = new Army();
            a.lat = f.optDouble("lat", Double.NaN); a.lon = f.optDouble("lon", Double.NaN);
            if (!ok(a.lat, a.lon)) continue;
            a.toLat = t == null ? a.lat : t.optDouble("lat", a.lat);
            a.toLon = t == null ? a.lon : t.optDouble("lon", a.lon);
            if (!ok(a.toLat, a.toLon)) { a.toLat = a.lat; a.toLon = a.lon; }
            String k = o.optString("kind", "soldiers");
            for (String kk : Army.KINDS) if (kk.equals(k)) a.kind = k;
            a.side = o.optInt("side", 0) == 1 ? 1 : 0;
            a.label = o.isNull("label") ? "" : o.optString("label", "").trim();
            if (a.label.length() > 28) a.label = a.label.substring(0, 28);
            m.armies.add(a);
        }
        JSONArray pe = j.optJSONArray("pending");
        if (pe != null) for (int i = 0; i < pe.length() && i < 5; i++) if (!pe.optString(i).trim().isEmpty()) m.pending.add(pe.optString(i).trim());
        return m;
    }

    /** Finds the places the person typed (Wikipedia, free). Returns the names that weren't found. */
    static List<String> resolve(Project pr) {
        List<String> lost = new ArrayList<>();
        for (Project.Scene s : pr.scenes) {
            for (String n : new ArrayList<>(s.map.pending)) {
                try {
                    Place p = MapGeo.search(n, pr.rtl());
                    if (p != null) { if (s.map.places.size() < 5) s.map.places.add(p); }
                    else lost.add(n);
                    s.map.pending.remove(n);
                } catch (Exception e) { lost.add(n); }   // no connection: tried again next time
            }
        }
        return lost;
    }
}
