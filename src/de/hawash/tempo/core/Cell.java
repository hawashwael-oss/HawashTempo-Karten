package de.hawash.tempo.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Ein Kartenfeld von ungefähr 5,5 mal 5,5 km. */
public final class Cell {
    public static final double DLAT = 0.05;
    public static final double DLON = 0.08;
    private static final int VERSION = 2;

    public int y;
    public int x;
    public final List<Way> ways = new ArrayList<>();
    public final List<Place> places = new ArrayList<>();

    public static int yOf(double lat) { return (int) Math.floor(lat / DLAT); }
    public static int xOf(double lon) { return (int) Math.floor(lon / DLON); }

    public static String query(int y, int x) { return query(y, x, 1, 1); }

    /** Abfrage für mehrere Felder auf einmal */
    static String query(int y, int x, int ny, int nx) {
        String box = String.format(Locale.ROOT, "(%.4f,%.4f,%.4f,%.4f)", y * DLAT, x * DLON, (y + ny) * DLAT, (x + nx) * DLON);
        return "[out:json][timeout:90];"
                + "way[\"highway\"~\"^(motorway|trunk|primary|secondary|tertiary)(_link)?$|^(unclassified|residential|living_street)$\"]"
                + box + ";out tags geom;"
                + "nwr[\"amenity\"~\"^(school|kindergarten)$\"]" + box + ";out tags center;";
    }

    /** Liest die Antwort des Kartenservers. Wirft einen Fehler, wenn sie unvollständig ist. */
    public static Cell fromJson(int y, int x, String json) { return fromJson(y, x, json, "de"); }

    /** land: Kürzel wie "at", null = unbekannt */
    public static Cell fromJson(int y, int x, String json, String land) {
        Object root = Json.parse(json);
        if (!(root instanceof Map)) throw new IllegalArgumentException("Keine Kartendaten");
        Map<?, ?> r = (Map<?, ?>) root;
        if (r.get("remark") instanceof String && ((String) r.get("remark")).contains("error"))
            throw new IllegalArgumentException("Kartenserver: " + r.get("remark"));
        if (!(r.get("elements") instanceof List)) throw new IllegalArgumentException("Keine Kartendaten");
        Cell c = new Cell();
        c.y = y;
        c.x = x;
        for (Object o : (List<?>) r.get("elements")) {
            Map<?, ?> e = (Map<?, ?>) o;
            Object tg = e.get("tags");
            if (!(tg instanceof Map)) continue;
            @SuppressWarnings("unchecked") Map<String, ?> t = (Map<String, ?>) tg;
            long id = ((Double) e.get("id")).longValue();
            if (Limit.str(t, "highway") != null && e.get("geometry") instanceof List) {
                Way w = way(id, t, (List<?>) e.get("geometry"), land);
                if (w != null) c.ways.add(w);
            } else if (Limit.str(t, "amenity") != null) {
                Map<?, ?> pos = e.get("center") instanceof Map ? (Map<?, ?>) e.get("center") : e;
                if (!(pos.get("lat") instanceof Double)) continue;
                Place p = new Place();
                p.id = id;
                p.school = "school".equals(t.get("amenity"));
                p.lat = e7(pos.get("lat"));
                p.lon = e7(pos.get("lon"));
                c.places.add(p);
            }
        }
        return c;
    }

    private static Way way(long id, Map<String, ?> t, List<?> g, String land) {
        int n = g.size();
        int[] lat = new int[n], lon = new int[n];
        for (int i = 0; i < n; i++) {
            if (!(g.get(i) instanceof Map)) return null;
            Map<?, ?> q = (Map<?, ?>) g.get(i);
            lat[i] = e7(q.get("lat"));
            lon[i] = e7(q.get("lon"));
        }
        return way(id, t, lat, lon, land);
    }

    static Way way(long id, Map<String, ?> t, int[] lat, int[] lon) { return way(id, t, lat, lon, "de"); }

    static Way way(long id, Map<String, ?> t, int[] lat, int[] lon, String land) {
        if (lat.length < 2 || "yes".equals(t.get("area"))) return null;
        Way w = new Way();
        w.id = id;
        w.lat = lat;
        w.lon = lon;
        w.highway = Limit.str(t, "highway");
        String name = Limit.str(t, "name");
        String ref = Limit.str(t, "ref");
        w.name = w.highway.startsWith("motorway") && ref != null ? ref.replace(";", " / ")
                : name != null ? name : ref != null ? ref.replace(";", " / ") : "";
        w.limitF = Limit.base(t, true, land);
        w.limitB = Limit.base(t, false, land);
        String c = Limit.str(t, "maxspeed:conditional");
        String cf = Limit.str(t, "maxspeed:forward:conditional");
        String cb = Limit.str(t, "maxspeed:backward:conditional");
        w.condF = cf != null ? cf : c != null ? c : "";
        w.condB = cb != null ? cb : c != null ? c : "";
        w.zone = Limit.isZone(t);
        String ow = Limit.str(t, "oneway");
        if ("yes".equals(ow) || "1".equals(ow) || "true".equals(ow)) w.oneway = 1;
        else if ("-1".equals(ow)) w.oneway = -1;
        else if (ow == null && (w.highway.equals("motorway") || "roundabout".equals(t.get("junction")))) w.oneway = 1;
        return w;
    }

    /** Nur die Straßen in einem Rechteck, damit die Suche klein bleibt */
    public Cell around(double s, double w, double n, double e) {
        Cell c = new Cell();
        int is = (int) (s * 1e7), iw = (int) (w * 1e7), in = (int) (n * 1e7), ie = (int) (e * 1e7);
        for (Way q : ways) for (int i = 0; i + 1 < q.lat.length; i++)
            if (Math.max(q.lat[i], q.lat[i + 1]) >= is && Math.min(q.lat[i], q.lat[i + 1]) <= in
                    && Math.max(q.lon[i], q.lon[i + 1]) >= iw && Math.min(q.lon[i], q.lon[i + 1]) <= ie) { c.ways.add(q); break; }
        return c;
    }

    private static int e7(Object d) { return (int) Math.round((Double) d * 1e7); }

    public void write(OutputStream os) throws IOException {
        try (DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new BufferedOutputStream(os)))) {
            o.writeInt(VERSION);
            o.writeInt(y);
            o.writeInt(x);
            o.writeInt(ways.size());
            for (Way w : ways) {
                o.writeLong(w.id);
                o.writeUTF(w.highway);
                o.writeUTF(w.name);
                o.writeInt(w.limitF);
                o.writeInt(w.limitB);
                o.writeUTF(w.condF);
                o.writeUTF(w.condB);
                o.writeBoolean(w.zone);
                o.writeInt(w.oneway);
                o.writeInt(w.lat.length);
                // Nur die Abstände speichern, das spart viel Platz
                for (int i = 0; i < w.lat.length; i++) {
                    o.writeInt(i == 0 ? w.lat[0] : w.lat[i] - w.lat[i - 1]);
                    o.writeInt(i == 0 ? w.lon[0] : w.lon[i] - w.lon[i - 1]);
                }
            }
            o.writeInt(places.size());
            for (Place p : places) { o.writeLong(p.id); o.writeBoolean(p.school); o.writeInt(p.lat); o.writeInt(p.lon); }
        }
    }

    public static Cell read(InputStream is) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(is)))) {
            if (in.readInt() != VERSION) throw new IOException("Altes Format");
            Cell c = new Cell();
            c.y = in.readInt();
            c.x = in.readInt();
            for (int k = in.readInt(); k > 0; k--) {
                Way w = new Way();
                w.id = in.readLong();
                w.highway = in.readUTF();
                w.name = in.readUTF();
                w.limitF = in.readInt();
                w.limitB = in.readInt();
                w.condF = in.readUTF();
                w.condB = in.readUTF();
                w.zone = in.readBoolean();
                w.oneway = in.readInt();
                int n = in.readInt();
                w.lat = new int[n];
                w.lon = new int[n];
                for (int i = 0; i < n; i++) {
                    w.lat[i] = in.readInt() + (i == 0 ? 0 : w.lat[i - 1]);
                    w.lon[i] = in.readInt() + (i == 0 ? 0 : w.lon[i - 1]);
                }
                c.ways.add(w);
            }
            for (int k = in.readInt(); k > 0; k--) {
                Place p = new Place();
                p.id = in.readLong();
                p.school = in.readBoolean();
                p.lat = in.readInt();
                p.lon = in.readInt();
                c.places.add(p);
            }
            return c;
        }
    }
}
