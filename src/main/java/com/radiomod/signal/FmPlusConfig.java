package com.radiomod.signal;

import net.minecraft.nbt.CompoundTag;

/** Custom IBOC model: 80% useful symbol rate, bandwidth shared across sidebands. */
public final class FmPlusConfig {
    public static final int CUSTOM = 5;
    public static final int E_DATA = 6;
    public static final int MODE_COUNT = 7;

    public boolean enabled, opus;
    private boolean dataOnly;
    public int mode, bandwidth = 100, modulation = 1, coding = 1, sidebands = 2, channels = 1, injectionDb = -20;
    public final CompoundTag[] services = new CompoundTag[8];
    public FmPlusConfig() { for (int i = 0; i < services.length; i++) services[i] = new CompoundTag(); }
    public int bandwidth() {
        return mode == E_DATA ? 16 : mode == CUSTOM ? bandwidth : new int[]{100,100,100,150,200}[mode];
    }
    private int sharedPreset() { return mode == E_DATA ? 0 : mode; }
    public int bits() { return mode == CUSTOM ? new int[]{1,2,4,6,8}[modulation] : new int[]{2,4,4,4,6}[sharedPreset()]; }
    public double codeRate() { return mode == CUSTOM ? new double[]{1,.5,.75,.875}[coding] : new double[]{.5,.5,.75,.75,.875}[sharedPreset()]; }
    public int channels() { return mode == CUSTOM ? channels : new int[]{1,2,2,2,4}[sharedPreset()]; }
    public int bitrate() { return (int)Math.floor(bandwidth() * .8 * bits() * codeRate()); }
    public double minimumSnr() {
        if (mode != CUSTOM) return new double[]{4,12,16,18,24}[sharedPreset()];
        return new double[]{4,4,12,21,29}[modulation] + (coding == 0 ? 8 : coding == 2 ? 4 : coding == 3 ? 6 : 0);
    }
    public int offsetKhz() { return 100 + (injectionDb + 30) * 2; }
    public int occupiedKhz() { return mode == E_DATA ? bandwidth() : bandwidth() + (injectionDb + 30) * 2; }
    public boolean isDataOnly() { return mode == E_DATA || dataOnly; }
    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("Enabled",enabled); t.putBoolean("Opus",opus); t.putInt("Mode",mode);
        t.putBoolean("DataOnly", dataOnly);
        t.putInt("Bandwidth",bandwidth); t.putInt("Modulation",modulation); t.putInt("Coding",coding);
        t.putInt("Sidebands",sidebands); t.putInt("Channels",channels); t.putInt("Injection",injectionDb);
        for(int i=0;i<8;i++) t.put("Service"+i,services[i]);
        return t;
    }
    public void load(CompoundTag t) {
        enabled=t.getBoolean("Enabled"); opus=t.getBoolean("Opus"); mode=Math.clamp(t.getInt("Mode"),0,MODE_COUNT - 1);
        dataOnly=t.getBoolean("DataOnly");
        bandwidth=Math.clamp(t.getInt("Bandwidth"),20,400); modulation=Math.clamp(t.getInt("Modulation"),0,4);
        coding=Math.clamp(t.getInt("Coding"),0,3); sidebands=Math.clamp(t.getInt("Sidebands"),1,2);
        channels=Math.clamp(t.getInt("Channels"),1,8); injectionDb=Math.clamp(t.getInt("Injection"),-30,0);
        for(int i=0;i<8;i++) services[i]=t.getCompound("Service"+i).copy();
    }
    public void set(String key,String value) {
        try {
            switch(key) {
                case "data_only" -> dataOnly=Boolean.parseBoolean(value);
                case "mode" -> mode=Math.clamp(Integer.parseInt(value),0,MODE_COUNT - 1);
                case "bandwidth" -> bandwidth=Math.clamp(Integer.parseInt(value),20,400);
                case "modulation" -> modulation=Math.clamp(Integer.parseInt(value),0,4);
                case "coding" -> coding=Math.clamp(Integer.parseInt(value),0,3);
                case "sidebands" -> sidebands=Math.clamp(Integer.parseInt(value),1,2);
                case "channels" -> channels=Math.clamp(Integer.parseInt(value),1,8);
                case "injection" -> injectionDb=Math.clamp(Integer.parseInt(value),-30,0);
                default -> {
                    String[] p=key.split("_",2); int index=Integer.parseInt(p[0]);
                    if(index<0||index>=8||p.length!=2) return;
                    int max=switch(p[1]){case "name"->64;case "rt"->256;case "cpty"->32;case "logo","stream","rturl"->1024;default->128;};
                    if(java.util.Set.of("name","rt","cpty","logo","stream","pty","ecc","lic","opInfo","rtplus","rtmode","rturl").contains(p[1]))
                        services[index].putString(p[1],value.substring(0,Math.min(max,value.length())));
                }
            }
        } catch(NumberFormatException ignored) { }
    }
}
