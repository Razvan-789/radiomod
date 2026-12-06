package com.radiomod;

/** Local DX3 screen palettes. */
public enum Dx3Theme {
    VIOLET("Violet", 0xFFB098FF, 0xFF1F2B46, 0xFF121420, 0xFF181E2F, 0xFF352A52),
    OCEAN("Ocean", 0xFF82D9FF, 0xFF173747, 0xFF101A26, 0xFF152837, 0xFF21475B),
    FOREST("Forest", 0xFFA9E794, 0xFF263D2D, 0xFF121E19, 0xFF1B2C23, 0xFF2D4935),
    AMBER("Amber", 0xFFFFCF80, 0xFF423227, 0xFF211915, 0xFF30241D, 0xFF553D26),
    ROSE("Rose", 0xFFFFAAC0, 0xFF432D3F, 0xFF231722, 0xFF332233, 0xFF563449),
    SLATE("Slate", 0xFFD4DCE9, 0xFF303A46, 0xFF171D24, 0xFF222B36, 0xFF3B495A);

    private final String label;
    private final int accent, top, bottom, panel, selected;

    Dx3Theme(String label, int accent, int top, int bottom, int panel, int selected) {
        this.label = label;
        this.accent = accent;
        this.top = top;
        this.bottom = bottom;
        this.panel = panel;
        this.selected = selected;
    }

    public String label() { return label; }
    public int accent() { return accent; }
    public int top() { return top; }
    public int bottom() { return bottom; }
    public int panel() { return panel; }
    public int selected() { return selected; }
}
