package de.hawash.tempo.core;

/** Ein Straßenstück aus OpenStreetMap. Koordinaten als Grad mal 10 Millionen. */
public final class Way {
    public long id;
    public String highway = "";
    public String name = "";
    public int limitF;
    public int limitB;
    public String condF = "";
    public String condB = "";
    public boolean zone;
    /** 0 = beide Richtungen, 1 = nur vorwärts, -1 = nur rückwärts */
    public int oneway;
    public int[] lat;
    public int[] lon;

    public int limit(boolean forward, int day, int minute) {
        return Limit.withTime(forward ? limitF : limitB, forward ? condF : condB, day, minute);
    }

    public boolean allows(boolean forward) { return oneway == 0 || (oneway == 1) == forward; }
}
