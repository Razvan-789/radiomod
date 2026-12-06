package com.radiomod.network;

/** A received programme with an explicit broadcast type. */
public record Dx3Station(Type type, int tuning, String sid, String mux, String label, String sortName,
                         String detail, int[] logoPixels) {
    public enum Type { FM, DAB, FM_PLUS, EFM_PLUS }
    public Dx3Station(boolean dab, int tuning, String sid, String mux, String label, String sortName,
                      String detail, int[] logoPixels) {
        this(dab ? Type.DAB : Type.FM, tuning, sid, mux, label, sortName, detail, logoPixels);
    }
    public boolean dab() { return type == Type.DAB; }
    public boolean fmPlus() { return type == Type.FM_PLUS || type == Type.EFM_PLUS; }
    public boolean digital() { return dab() || fmPlus(); }
    public String typeLabel() { return switch(type) { case FM -> "FM"; case DAB -> "DAB"; case FM_PLUS -> "FM+"; case EFM_PLUS -> "eFM+"; }; }
    public boolean sameStation(Dx3Station other) {
        if (other == null || type != other.type || !sid.equals(other.sid) || !mux.equals(other.mux)) return false;
        return tuning == other.tuning || type == Type.FM && !sid.isBlank();
    }
}
