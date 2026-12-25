package de.hawash.tempo.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Verkettet kurze Straßenstücke zu langen, einfachen Linien. Nur zum Zeichnen, nicht für Limits. */
public final class ChainTool {
    private static String kind(Way w) {
        return w.highway.startsWith("motorway") ? "motorway" : w.highway.startsWith("trunk") || w.highway.startsWith("primary") ? "primary" : "secondary";
    }

    static Cell chain(Iterable<Way> ways, double step) {
        Map<String, List<Way>> start = new HashMap<>();
        Map<String, Integer> end = new HashMap<>();
        List<Way> all = new ArrayList<>();
        for (Way w : ways) {
            if (w.highway.endsWith("_link")) continue;
            all.add(w);
            int n = w.lat.length - 1;
            start.computeIfAbsent(key(w, 0), k -> new ArrayList<>(2)).add(w);
            end.merge(key(w, n), 1, Integer::sum);
        }
        Cell out = new Cell();
        Set<Way> done = new HashSet<>();
        for (int pass = 0; pass < 2; pass++) for (Way first : all) {
            if (done.contains(first) || (pass == 0 && end.containsKey(key(first, 0)))) continue;
            List<int[]> pts = new ArrayList<>();
            pts.add(new int[]{first.lat[0], first.lon[0]});
            int[] tail = pts.get(0);
            for (Way w = first; w != null && done.add(w); ) {
                for (int i = 1; i < w.lat.length; i++) {
                    int[] l = pts.get(pts.size() - 1);
                    tail = new int[]{w.lat[i], w.lon[i]};
                    if (Math.hypot((tail[0] - l[0]) * 0.011132, (tail[1] - l[1]) * 0.0070) >= step) pts.add(tail);
                }
                Way next = null;
                for (Way q : start.getOrDefault(key(w, w.lat.length - 1), new ArrayList<>())) if (!done.contains(q)) { next = q; break; }
                w = next;
            }
            if (pts.get(pts.size() - 1) != tail) pts.add(tail);
            if (pts.size() < 2) continue;
            Way s = new Way();
            s.highway = kind(first);
            s.lat = new int[pts.size()];
            s.lon = new int[pts.size()];
            for (int i = 0; i < s.lat.length; i++) { s.lat[i] = pts.get(i)[0]; s.lon[i] = pts.get(i)[1]; }
            out.ways.add(s);
        }
        return out;
    }

    private static String key(Way w, int i) { return kind(w).charAt(0) + ":" + w.lat[i] + "," + w.lon[i]; }
}
