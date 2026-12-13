package com.edhome.desktop;

import java.awt.Color;
import java.awt.Font;
import java.io.InputStream;
import java.util.ArrayList;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;

/** Optional values from the approved mock-up. No settings or data besides the appearance key. */
final class DesktopGraphite {
    static final Color BG=new Color(0x10161C),SURFACE=new Color(0x1A232C),
        INK=new Color(0xF4F7FA),MUTED=new Color(0xB2BEC9),MINT=new Color(0x7DDFC4),
        EDGE=new Color(0x344351),TRACK=new Color(0x2B3946),YELLOW=new Color(0xF4BF64),
        MINT_SURFACE=new Color(0x17342F);
    static final Color MONO_BG=Color.BLACK,MONO_SURFACE=new Color(0x141414),
        MONO_INK=Color.WHITE,MONO_MUTED=new Color(0xADADAD),
        MONO_EDGE=new Color(0x3A3A3A),MONO_TRACK=new Color(0x333333),
        MONO_SELECTION=new Color(0x454545);
    private DesktopGraphite() {}

    static void install(boolean monochrome) {
        Color surface=monochrome?MONO_SURFACE:SURFACE;
        Color ink=monochrome?MONO_INK:INK;
        Color accent=monochrome?MONO_INK:MINT;
        Color edge=monochrome?MONO_EDGE:EDGE;
        Color track=monochrome?MONO_TRACK:TRACK;
        Color selection=monochrome?MONO_SELECTION:MINT_SURFACE;
        Font regular=font("/fonts/inter_regular.ttf",Font.PLAIN);
        Font bold=font("/fonts/inter_bold.ttf",Font.BOLD);
        for(Object key:new ArrayList<>(UIManager.getDefaults().keySet())) {
            Object value=UIManager.get(key);
            if(value instanceof Font) {
                Font previous=(Font)value;
                UIManager.put(key,new FontUIResource((previous.isBold()?bold:regular)
                    .deriveFont(previous.getSize2D())));
            }
        }
        for(String widget:new String[]{"Panel","OptionPane","Viewport","ScrollPane","TabbedPane",
                "ToolBar","SplitPane","PopupMenu","Menu","MenuItem"})
            set(widget+".background",surface);
        for(String widget:new String[]{"Label","OptionPane","Button","ToggleButton","CheckBox",
                "RadioButton","TextField","PasswordField","TextArea","ComboBox","List","Tree",
                "Table","TableHeader","TabbedPane","PopupMenu","Menu","MenuItem","ToolTip"})
            set(widget+".foreground",ink);
        for(String widget:new String[]{"Button","ToggleButton","CheckBox","RadioButton","TextField",
                "PasswordField","TextArea","ComboBox","List","Tree","Table","TableHeader","ToolTip"})
            set(widget+".background",surface);
        for(String widget:new String[]{"TextField","TextArea","PasswordField"})
            set(widget+".caretForeground",accent);
        set("Table.gridColor",edge);
        set("TabbedPane.selected",track);
        for(String widget:new String[]{"List","Table","ComboBox","MenuItem","Menu"}) {
            set(widget+".selectionBackground",selection);
            set(widget+".selectionForeground",ink);
        }
        set("Tree.selectionBackground",selection);
        set("Tree.selectionForeground",ink);
        set("OptionPane.messageForeground",ink);
    }

    private static Font font(String path,int style) {
        try(InputStream asset=DesktopGraphite.class.getResourceAsStream(path)) {
            if(asset!=null)return Font.createFont(Font.TRUETYPE_FONT,asset);
        }catch(Exception unavailable) {
            // Logical font keeps the appearance usable on an unusual runtime.
        }
        return new Font(Font.SANS_SERIF,style,12);
    }

    private static void set(String key,Color value) {UIManager.put(key,new ColorUIResource(value));}
}
