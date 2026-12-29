package de.hawash.tempo.core;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Baut aus OpenStreetMap-Daten ein Kartenpaket für ein Bundesland. Felder am Rand sind vollständig, auch über die Grenze. */
public final class PackTool {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("orte")) { towns(a[1], a[2]); return; }
        List<double[]> poly = poly(new File(a[1]));
        if (a[0].equals("rand")) { rand(poly); return; }
        pack(a[0], poly, new File(a[2]), a.length > 3 ? a[3] : "de");
    }

    /** Rechteck für osmium, auf ganze Felder gerundet */
    private static void rand(List<double[]> p) {
        double s = 90, n = -90, w = 180, e = -180;
        for (double[] r : p) for (int i = 0; i < r.length; i += 2) { w = Math.min(w, r[i]); e = Math.max(e, r[i]); s = Math.min(s, r[i + 1]); n = Math.max(n, r[i + 1]); }
        System.out.printf(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f%n", Cell.xOf(w) * Cell.DLON, Cell.yOf(s) * Cell.DLAT, (Cell.xOf(e) + 1) * Cell.DLON, (Cell.yOf(n) + 1) * Cell.DLAT);
    }

    private static List<double[]> poly(File f) throws Exception {
        List<double[]> r = new ArrayList<>();
        List<Double> cur = null;
        boolean hole = false;
        for (String l : Files.readAllLines(f.toPath())) {
            String[] t = l.trim().split("\\s+");
            if (t.length == 2) { cur.add(Double.parseDouble(t[0])); cur.add(Double.parseDouble(t[1])); }
            else if (l.trim().equals("END")) {
                if (cur != null && !hole && cur.size() > 5) r.add(cur.stream().mapToDouble(Double::doubleValue).toArray());
                cur = null;
            } else { hole = l.startsWith("!"); cur = new ArrayList<>(); }
        }
        if (r.isEmpty()) throw new IllegalStateException("Kein Umriss");
        return r;
    }

    private static boolean in(List<double[]> p, double x, double y) {
        for (double[] r : p) {
            boolean c = false;
            for (int i = 0, j = r.length - 2; i < r.length; j = i, i += 2)
                if ((r[i + 1] > y) != (r[j + 1] > y) && x < (r[j] - r[i]) * (y - r[i + 1]) / (r[j + 1] - r[i + 1]) + r[i]) c = !c;
            if (c) return true;
        }
        return false;
    }

    private static long key(int y, int x) { return y * 100000L + x; }
    private static int e7(Object d) { return (int) Math.round((Double) d * 1e7); }

    private static void pack(String json, List<double[]> poly, File out, String land) throws Exception {
        Map<Long, Cell> cells = new HashMap<>();
        double s = 90, n1 = -90, w1 = 180, e1 = -180;
        for (double[] r : poly) for (int i = 0; i < r.length; i += 2) { w1 = Math.min(w1, r[i]); e1 = Math.max(e1, r[i]); s = Math.min(s, r[i + 1]); n1 = Math.max(n1, r[i + 1]); }
        // Zusatz fürs Ausland: vereinfachte große Straßen zum Zeichnen. Für Deutschland stecken sie in der App.
        boolean draw = !land.equals("de");
        Map<Long, Way> big = new HashMap<>(), fast = new HashMap<>();
        for (int y = Cell.yOf(s); y <= Cell.yOf(n1); y++) for (int x = Cell.xOf(w1); x <= Cell.xOf(e1); x++) {
            boolean t = false;
            for (int i = 0; i <= 4 && !t; i++) for (int j = 0; j <= 4 && !t; j++) t = in(poly, (x + j / 4.0) * Cell.DLON, (y + i / 4.0) * Cell.DLAT);
            if (t) { Cell c = new Cell(); c.y = y; c.x = x; cells.put(key(y, x), c); }
        }
        Set<String> seen = new HashSet<>();
        try (BufferedReader in = Files.newBufferedReader(new File(json).toPath())) {
            for (String l; (l = in.readLine()) != null; ) {
                l = l.replace("\u001e", "").trim();
                if (l.isEmpty()) continue;
                Map<?, ?> f = (Map<?, ?>) Json.parse(l), g = (Map<?, ?>) f.get("geometry");
                @SuppressWarnings("unchecked") Map<String, Object> t = (Map<String, Object>) f.get("properties");
                boolean line = "LineString".equals(g.get("type"));
                if (t.get("highway") instanceof String && !line) continue;
                long id = ((Double) t.get("@id")).longValue();
                if (!seen.add(t.get("@type") + "/" + id)) continue;
                if (t.get("highway") instanceof String && "way".equals(t.get("@type"))) {
                    List<?> co = (List<?>) g.get("coordinates");
                    int n = co.size();
                    int[] la = new int[n], lo = new int[n];
                    for (int i = 0; i < n; i++) { la[i] = e7(((List<?>) co.get(i)).get(1)); lo[i] = e7(((List<?>) co.get(i)).get(0)); }
                    // Nachbarland am Rand: dort gelten andere Regeln für verkehrsberuhigte Bereiche
                    boolean home = !"living_street".equals(t.get("highway")) || in(poly, lo[0] / 1e7, la[0] / 1e7);
                    Way w = Cell.way(id, t, la, lo, home ? land : null);
                    if (w == null) continue;
                    spread(w, cells);
                    if (draw && w.highway.matches("motorway|trunk|primary|secondary")) big.put(id, w);
                    if (draw && w.highway.matches("motorway|trunk")) fast.put(id, w);
                } else if (t.get("amenity") instanceof String) {
                    double[] b = {90, -90, 180, -180};
                    box((List<?>) g.get("coordinates"), b);
                    Place p = new Place();
                    p.id = id;
                    p.school = "school".equals(t.get("amenity"));
                    p.lat = e7((b[0] + b[1]) / 2);
                    p.lon = e7((b[2] + b[3]) / 2);
                    Cell c = cells.get(key(Cell.yOf(p.lat / 1e7), Cell.xOf(p.lon / 1e7)));
                    if (c != null) c.places.add(p);
                }
            }
        }
        long ways = 0;
        int n = 0;
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            z.setMethod(ZipOutputStream.STORED);
            for (Cell c : cells.values()) {
                if (c.ways.isEmpty()) continue;
                put(z, c.y + "_" + c.x + ".bin", c);
                ways += c.ways.size();
                n++;
            }
            if (draw) {
                Map<Long, List<Way>> blocks = new HashMap<>();
                for (Way w : big.values()) {
                    Set<Long> k = new HashSet<>();
                    for (int i = 0; i < w.lat.length; i++) k.add(key(Math.floorDiv(Cell.yOf(w.lat[i] / 1e7), 10), Math.floorDiv(Cell.xOf(w.lon[i] / 1e7), 10)));
                    for (Long q : k) blocks.computeIfAbsent(q, m -> new ArrayList<>()).add(w);
                }
                for (Map.Entry<Long, List<Way>> e : blocks.entrySet()) {
                    int by = (int) Math.floorDiv(e.getKey() + 50000, 100000L), bx = (int) (e.getKey() - by * 100000L);
                    put(z, "m_" + by + "_" + bx + ".bin", ChainTool.chain(e.getValue(), 250));
                }
                put(z, "uebersicht.bin", ChainTool.chain(fast.values(), 900));
            }
        }
        if (ways < 5000) throw new IllegalStateException("Zu wenig Straßen: " + ways);
        System.out.println("FERTIG " + out.getName() + ": " + n + " Felder, " + ways + " Straßenstücke, " + out.length() / 1048576 + " MB");
    }

    private static void put(ZipOutputStream z, String name, Cell c) throws Exception {
        for (Way w : c.ways) { if (w.name == null) w.name = ""; if (w.condF == null) w.condF = ""; if (w.condB == null) w.condB = ""; }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        c.write(b);
        byte[] d = b.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(d);
        ZipEntry e = new ZipEntry(name);
        e.setSize(d.length);
        e.setCompressedSize(d.length);
        e.setCrc(crc.getValue());
        z.putNextEntry(e);
        z.write(d);
        z.closeEntry();
    }

    /** Städte: Rang, Ort, deutscher Name, Name im Land */
    private static void towns(String in, String out) throws Exception {
        List<String> r = new ArrayList<>();
        for (String l : Files.readAllLines(new File(in).toPath())) {
            l = l.replace("\u001e", "").trim();
            if (l.isEmpty()) continue;
            Map<?, ?> f = (Map<?, ?>) Json.parse(l), t = (Map<?, ?>) f.get("properties"), g = (Map<?, ?>) f.get("geometry");
            if (!"Point".equals(g.get("type")) || !(t.get("name") instanceof String) || !(t.get("place") instanceof String)) continue;
            List<?> c = (List<?>) g.get("coordinates");
            long pop = 0;
            try { pop = Long.parseLong(String.valueOf(t.get("population")).replaceAll("[^0-9]", "")); } catch (NumberFormatException ignored) { }
            boolean city = "city".equals(t.get("place"));
            if (!city && pop > 0 && pop < 5000) continue;
            String n = (String) t.get("name"), de = n;
            // Griechische und kyrillische Namen sonst in lateinischer Schrift
            String[] other = n.matches(".*[\\u0370-\\uffff].*") ? new String[]{"name:de", "name:en", "int_name", "name:sr-Latn"} : new String[]{"name:de"};
            for (String k : other) if (t.get(k) instanceof String) { de = (String) t.get(k); break; }
            r.add((city ? pop > 400000 ? 0 : 1 : 2) + String.format(Locale.ROOT, "\t%.4f\t%.4f\t%s\t%s", (Double) c.get(1), (Double) c.get(0), de.replace('\t', ' '), n.replace('\t', ' ')));
        }
        java.util.Collections.sort(r);
        Files.write(new File(out).toPath(), (String.join("\n", r) + "\n").getBytes("UTF-8"));
        System.out.println("ORTE " + out + ": " + r.size());
    }

    private static void spread(Way w, Map<Long, Cell> cells) {
        int ly = Integer.MAX_VALUE, hy = Integer.MIN_VALUE, lx = ly, hx = hy;
        for (int i = 0; i < w.lat.length; i++) { ly = Math.min(ly, w.lat[i]); hy = Math.max(hy, w.lat[i]); lx = Math.min(lx, w.lon[i]); hx = Math.max(hx, w.lon[i]); }
        for (int y = Cell.yOf(ly / 1e7); y <= Cell.yOf(hy / 1e7); y++) for (int x = Cell.xOf(lx / 1e7); x <= Cell.xOf(hx / 1e7); x++) {
            Cell c = cells.get(key(y, x));
            if (c == null) continue;
            int s = e7(y * Cell.DLAT), v = e7(x * Cell.DLON), n = e7((y + 1) * Cell.DLAT), e = e7((x + 1) * Cell.DLON);
            for (int i = 0; i + 1 < w.lat.length; i++)
                if (Math.max(w.lat[i], w.lat[i + 1]) >= s && Math.min(w.lat[i], w.lat[i + 1]) <= n && Math.max(w.lon[i], w.lon[i + 1]) >= v && Math.min(w.lon[i], w.lon[i + 1]) <= e) { c.ways.add(w); break; }
        }
    }

    private static void box(List<?> l, double[] b) {
        if (l.get(0) instanceof Double) {
            double x = (Double) l.get(0), y = (Double) l.get(1);
            b[0] = Math.min(b[0], y); b[1] = Math.max(b[1], y); b[2] = Math.min(b[2], x); b[3] = Math.max(b[3], x);
        } else for (Object o : l) box((List<?>) o, b);
    }
}
