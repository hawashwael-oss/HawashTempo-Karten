package de.hawash.tempo.core;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Liest Tempolimits aus OpenStreetMap-Angaben. Im Zweifel lieber UNKNOWN als ein falsches Limit. */
public final class Limit {
    public static final int UNKNOWN = 0;
    public static final int NONE = -1;
    public static final int WALK = -2;
    public static final int VARIABLE = -3;

    private static final Pattern NUM = Pattern.compile("^(\\d{1,3})\\s*(mph|km/h|kmh)?$");
    private static final Pattern ZONE = Pattern.compile("^[A-Z]{2}:(?:zone:?)?(\\d{2})$");
    private static final Pattern COND = Pattern.compile("([^@;]+)@\\s*(\\([^)]*\\)|[^;(]+)");
    private static final Pattern TIME = Pattern.compile("(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})");
    private static final String[] DAYS = {"mo", "tu", "we", "th", "fr", "sa", "su"};

    private Limit() { }

    public static int parse(String raw) {
        if (raw == null) return UNKNOWN;
        String v = raw.trim();
        if (v.isEmpty()) return UNKNOWN;
        Matcher m = NUM.matcher(v.toLowerCase(Locale.ROOT));
        if (m.matches()) {
            int n = Integer.parseInt(m.group(1));
            if ("mph".equals(m.group(2))) n = (int) Math.round(n * 1.609344);
            return n >= 5 && n <= 160 ? n : UNKNOWN;
        }
        m = ZONE.matcher(v);
        if (m.matches()) return Integer.parseInt(m.group(1));
        switch (v) {
            case "none": case "DE:motorway": return NONE;
            case "walk": case "DE:walk": case "DE:living_street": case "AT:living_street": return WALK;
            case "signals": case "variable": return VARIABLE;
            case "DE:urban": case "AT:urban": case "CH:urban": case "FR:urban": case "LU:urban": case "NL:urban": case "DK:urban": case "PL:urban": case "CZ:urban": return 50;
            case "DE:rural": case "AT:rural": return 100;
            // Frankreich fehlt: außerorts gilt je nach Departement 80 oder 90. Belgien fehlt: je nach Region 70 oder 90.
            case "CH:rural": case "NL:rural": case "DK:rural": return 80;
            case "LU:rural": case "PL:rural": case "CZ:rural": return 90;
            case "AT:motorway": case "LU:motorway": case "DK:motorway": case "CZ:motorway": return 130;
            case "CH:motorway": case "BE:motorway": return 120;
            case "PL:motorway": return 140;
            // Nur eindeutige Fälle. Es fehlen zum Beispiel Griechenland und Irland (Regeln geändert), Spanien innerorts (20, 30 oder 50) und das Baltikum außerorts (Schotter).
            case "TR:urban": case "IT:urban": case "PT:urban": case "SE:urban": case "NO:urban": case "FI:urban": case "IS:urban": case "SK:urban": case "HU:urban": case "SI:urban": case "HR:urban": case "BA:urban": case "RS:urban": case "MK:urban": case "BG:urban": case "RO:urban": case "MD:urban": case "UA:urban": case "LT:urban": case "LV:urban": case "EE:urban": return 50;
            case "BY:urban": return 60;
            case "SE:rural": return 70;
            case "NO:rural": case "FI:rural": case "BA:rural": case "RS:rural": return 80;
            case "TR:rural": case "IT:rural": case "ES:rural": case "PT:rural": case "SK:rural": case "HU:rural": case "SI:rural": case "BG:rural": case "RO:rural": case "MD:rural": case "UA:rural": case "BY:rural": return 90;
            case "ES:motorway": case "PT:motorway": case "IE:motorway": return 120;
            case "IT:motorway": case "SK:motorway": case "HU:motorway": case "SI:motorway": case "HR:motorway": case "BA:motorway": case "RS:motorway": case "GR:motorway": case "RO:motorway": case "UA:motorway": return 130;
            case "BG:motorway": return 140;
            case "GB:nsl_single": return 97; // 60 mph
            case "GB:nsl_dual": case "GB:motorway": return 113; // 70 mph
            default: return UNKNOWN;
        }
    }

    /** Verkehrsberuhigter Bereich ohne Zahl am Schild. Unbekanntes Land: lieber nichts anzeigen. */
    static int living(String land) {
        if (land == null) return UNKNOWN;
        switch (land) {
            case "de": case "at": case "se": case "no": case "hr": case "rs": return WALK;
            case "nl": case "dk": return 15;
            case "ch": case "li": case "fr": case "be": case "lu": case "pl": case "cz": case "es": case "fi": case "hu": case "by": case "ua": return 20;
            default: return UNKNOWN;
        }
    }

    /** Limit ohne Zeitregel für eine Fahrtrichtung. */
    public static int base(Map<String, ?> t, boolean forward) { return base(t, forward, "de"); }

    static int base(Map<String, ?> t, boolean forward, String land) {
        String highway = str(t, "highway");
        String var = str(t, "maxspeed:variable");
        if (var != null && !"no".equals(var)) return VARIABLE;
        int n = parse(str(t, forward ? "maxspeed:forward" : "maxspeed:backward"));
        if (n == UNKNOWN) n = parse(str(t, "maxspeed"));
        if (n != UNKNOWN) return n;
        if (str(t, "maxspeed") != null) return UNKNOWN; // Angabe da, aber nicht verständlich
        if ("living_street".equals(highway)) return living(land);
        boolean fast = highway != null && (highway.startsWith("motorway") || highway.startsWith("trunk"));
        for (String k : new String[]{"maxspeed:type", "source:maxspeed", "zone:maxspeed", "zone:traffic"}) {
            int d = parse(str(t, k));
            if (d > 0 && !(fast && d >= 100)) return d;
            if (d == WALK) return d;
        }
        return UNKNOWN;
    }

    public static boolean isZone(Map<String, ?> t) {
        for (String k : new String[]{"maxspeed:type", "source:maxspeed", "zone:maxspeed"}) {
            String v = str(t, k);
            if (v != null && (v.toLowerCase(Locale.ROOT).contains("zone") || "DE:30".equals(v))) return true;
        }
        return false;
    }

    /** Wendet Zeitregeln an, zum Beispiel "30 @ (22:00-06:00)". day: 1 = Montag bis 7 = Sonntag. */
    public static int withTime(int base, String cond, int day, int minute) {
        if (cond == null || cond.isEmpty()) return base;
        int res = base;
        Matcher m = COND.matcher(cond);
        while (m.find()) {
            int v = parse(m.group(1));
            if (v == UNKNOWN) continue;
            String c = m.group(2).trim();
            if (c.startsWith("(")) c = c.substring(1, c.length() - 1);
            if (applies(c, day, minute)) res = v;
        }
        return res;
    }

    static boolean applies(String cond, int day, int minute) {
        for (String rule : cond.split(";")) {
            String r = rule.trim().toLowerCase(Locale.ROOT);
            if (r.isEmpty() || r.contains("off")) continue;
            Matcher tm = TIME.matcher(r);
            int first = r.length();
            if (tm.find()) first = tm.start();
            boolean[] on = days(r.substring(0, first));
            if (on == null) continue; // zum Beispiel "wet" oder Gewicht: gilt nicht sicher
            int prev = day == 1 ? 7 : day - 1;
            tm.reset();
            boolean any = false;
            while (tm.find()) {
                any = true;
                int a = Integer.parseInt(tm.group(1)) * 60 + Integer.parseInt(tm.group(2));
                int b = Integer.parseInt(tm.group(3)) * 60 + Integer.parseInt(tm.group(4));
                if (a < b) {
                    if (on[day] && minute >= a && minute < b) return true;
                } else if ((on[day] && minute >= a) || (on[prev] && minute < b)) {
                    return true;
                }
            }
            String rest = r.substring(first).replaceAll(TIME.pattern(), "").replaceAll("[\\s,]", "");
            if (!any && rest.isEmpty() && !r.isEmpty() && on[day] && first > 0) return true;
        }
        return false;
    }

    private static boolean[] days(String part) {
        boolean[] on = new boolean[8];
        String p = part.replace(",", " ").trim();
        if (p.isEmpty()) { java.util.Arrays.fill(on, true); return on; }
        boolean found = false;
        for (String tok : p.replaceAll("\\s*-\\s*", "-").split("\\s+")) {
            if (tok.equals("ph") || tok.equals("sh")) continue;
            String[] ab = tok.split("-");
            int a = idx(ab[0]);
            int b = ab.length > 1 ? idx(ab[1]) : a;
            if (a < 0 || b < 0 || ab.length > 2) return null;
            for (int i = a; ; i = (i + 1) % 7) { on[i + 1] = true; if (i == b) break; }
            found = true;
        }
        return found ? on : null;
    }

    private static int idx(String d) {
        for (int i = 0; i < 7; i++) if (DAYS[i].equals(d)) return i;
        return -1;
    }

    static String str(Map<String, ?> t, String k) {
        Object o = t.get(k);
        return o instanceof String ? (String) o : null;
    }
}
