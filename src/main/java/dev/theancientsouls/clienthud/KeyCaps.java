package dev.theancientsouls.clienthud;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.KeybindContents;
import org.lwjgl.glfw.GLFW;

/** Client presentation only. Keep both the network arguments and stored item names semantic. */
public final class KeyCaps {
    // One glyph per cap stops wrapping inside "Shift" or "Page Down". See tools/GenerateKeyCaps.java.
    private static final char FIRST = '\uef40';
    private static final int KEY_COLOR = 0xE6E6E6;
    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final String[] SPECIAL = {
        "shift","ctrl","alt","esc","tab","enter","space","pgup","pgdn","home","end","del","ins","back",
        "caps","cmd","win","lsh","rsh","lct","rct","lal","ral","num","up","dn","lt","rt","arrows"
    };
    private static final String[] POINTER = {"left","right","middle","wheel","wheel_up","wheel_down","drag","unbound","move"};
    private static final String[] SPOKEN = {
        "Shift","Ctrl","Alt","escape","tab","enter","space","page.up","page.down","home","end","delete","insert","backspace",
        "caps.lock","Cmd","Win","left.shift","right.shift","left.control","right.control","left.alt","right.alt","num.lock",
        "up","down","left","right","arrows"
    };
    private static final Pattern TOKEN = Pattern.compile("\\{key:([a-zA-Z0-9_.-]+)}");
    private KeyCaps() {}

    private static String icon(int index) { return String.valueOf((char)(FIRST + index)); }

    private static String speak(int index) {
        if (index<36) return LETTERS.substring(index,index+1).toUpperCase(Locale.ROOT);
        if (index<64) {
            String id=SPOKEN[index-36];
            return Character.isUpperCase(id.charAt(0)) ? id : Component.translatable("key.keyboard."+id).getString();
        }
        if (index<65) return Component.translatable("input.the_ancient_souls.arrows").getString();
        if (index<90) return "F"+(index-64);
        if (index<95) return Component.translatable("key.mouse",index-86).getString();
        if (index<98) return Component.translatable("key.mouse."+POINTER[index-95]).getString();
        if (index==102) return ""; // the unavailable glyph is already followed by localized text
        String action = index==101 ? "drag" : index==103 ? "arrows" : "wheel";
        String direction = index==99 ? "up" : index==100 ? "down" : "";
        return Component.translatable("input.the_ancient_souls."+action).getString()
                + (direction.isEmpty() ? "" : " "+Component.translatable("key.keyboard."+direction).getString());
    }

    public static String spoken(String text) {
        StringBuilder result=null;
        int start=0;
        for(int i=0;i<text.length();i++) {
            int index=text.charAt(i)-FIRST;
            if (index<0 || index>=104) continue;
            if (result==null) result=new StringBuilder();
            result.append(text,start,i).append(' ').append(speak(index)).append(' ');
            start=i+1;
        }
        return result==null ? text : result.append(text,start,text.length()).toString();
    }

    public static Component key(KeyMapping mapping) {
        return Component.literal(resolve(mapping)).withColor(KEY_COLOR);
    }

    public static Component fixed(String name) {
        return Component.literal(cap(name)).withColor(KEY_COLOR);
    }

    public static Component chord(Component... keys) {
        var result = Component.empty();
        String previous = "";
        for (Component key : keys) {
            String next = key.getString();
            if (next.isEmpty() || next.equals(previous)) continue;
            if (!previous.isEmpty() && next.startsWith(previous + "+")) next = next.substring(previous.length()+1);
            if (!previous.isEmpty()) result.append("+");
            result.append(next);
            previous = next;
        }
        return result.withColor(KEY_COLOR);
    }

    private static String cap(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (key.length()==1 && LETTERS.indexOf(key)>=0) return icon(LETTERS.indexOf(key));
        if (key.equals("ctrl") && Minecraft.ON_OSX) key = "cmd";
        for (int i=0;i<SPECIAL.length;i++) if (SPECIAL[i].equals(key)) return icon(36+i);
        for (int i=0;i<POINTER.length;i++) if (POINTER[i].equals(key)) return icon(95+i);
        if (key.matches("f([1-9]|1[0-9]|2[0-5])")) return icon(64+Integer.parseInt(key.substring(1)));
        return "["+name+"]";
    }

    private static String resolve(KeyMapping mapping) {
        if (mapping == null || mapping.isUnbound()) {
            return cap("unbound") + Component.translatable("input.the_ancient_souls.unbound").getString();
        }
        String button = button(mapping.getKey());
        String modifier = switch(mapping.getKeyModifier()) {
            case SHIFT -> cap("shift");
            case CONTROL -> cap("ctrl");
            case ALT -> cap("alt");
            default -> "";
        };
        return modifier.isEmpty() ? button : modifier+"+"+button;
    }

    private static String button(InputConstants.Key key) {
        int k = key.getValue();
        if (key.getType()==InputConstants.Type.MOUSE) {
            if (k>=0 && k<3) return icon(95+k);
            if (k>=3 && k<8) return icon(90+k-3);
            return "[M"+(k+1)+"]";
        }
        if (key.getType()==InputConstants.Type.KEYSYM) {
            if (k>=GLFW.GLFW_KEY_F1 && k<=GLFW.GLFW_KEY_F25) return icon(65+k-GLFW.GLFW_KEY_F1);
            String label = switch(k) {
                case GLFW.GLFW_KEY_SPACE -> "space";
                case GLFW.GLFW_KEY_ESCAPE -> "esc";
                case GLFW.GLFW_KEY_TAB -> "tab";
                case GLFW.GLFW_KEY_ENTER -> "enter";
                case GLFW.GLFW_KEY_PAGE_UP -> "pgup";
                case GLFW.GLFW_KEY_PAGE_DOWN -> "pgdn";
                case GLFW.GLFW_KEY_LEFT_SHIFT -> "lsh";
                case GLFW.GLFW_KEY_RIGHT_SHIFT -> "rsh";
                case GLFW.GLFW_KEY_LEFT_CONTROL -> "lct";
                case GLFW.GLFW_KEY_RIGHT_CONTROL -> "rct";
                case GLFW.GLFW_KEY_LEFT_ALT -> "lal";
                case GLFW.GLFW_KEY_RIGHT_ALT -> "ral";
                case GLFW.GLFW_KEY_UP -> "up";
                case GLFW.GLFW_KEY_DOWN -> "dn";
                case GLFW.GLFW_KEY_LEFT -> "lt";
                case GLFW.GLFW_KEY_RIGHT -> "rt";
                case GLFW.GLFW_KEY_BACKSPACE -> "back";
                case GLFW.GLFW_KEY_DELETE -> "del";
                case GLFW.GLFW_KEY_INSERT -> "ins";
                case GLFW.GLFW_KEY_HOME -> "home";
                case GLFW.GLFW_KEY_END -> "end";
                case GLFW.GLFW_KEY_CAPS_LOCK -> "caps";
                case GLFW.GLFW_KEY_NUM_LOCK -> "num";
                case GLFW.GLFW_KEY_LEFT_SUPER, GLFW.GLFW_KEY_RIGHT_SUPER -> Minecraft.ON_OSX ? "cmd" : "win";
                default -> null;
            };
            if (label!=null) return cap(label);
            if (k>=GLFW.GLFW_KEY_KP_0 && k<=GLFW.GLFW_KEY_KP_9) return cap("num")+cap(Integer.toString(k-GLFW.GLFW_KEY_KP_0));
            if (k==GLFW.GLFW_KEY_KP_ENTER) return cap("num")+cap("enter");
            if (k>=GLFW.GLFW_KEY_KP_DECIMAL && k<=GLFW.GLFW_KEY_KP_ADD)
                return cap("num")+cap("./*-+".substring(k-GLFW.GLFW_KEY_KP_DECIMAL,k-GLFW.GLFW_KEY_KP_DECIMAL+1));
            if (k==GLFW.GLFW_KEY_KP_EQUAL) return cap("num")+cap("=");
            if (k==GLFW.GLFW_KEY_PRINT_SCREEN) return "[PrtSc]";
            if (k==GLFW.GLFW_KEY_SCROLL_LOCK) return "[ScrLk]";
            if (k==GLFW.GLFW_KEY_PAUSE) return "[Pause]";
        }
        // Respect the active keyboard layout (e.g. AZERTY), including scan codes.
        return cap(key.getDisplayName().getString());
    }

    private static KeyMapping lookup(String name) {
        Minecraft game = Minecraft.getInstance();
        if (game==null || game.options==null) return null;
        for (var key:game.options.keyMappings) if (key.getName().equals(name)) return key;
        return null;
    }

    /** The decomposed translation is cached by vanilla. Resolve the key at visit time, not once on login. */
    private record Binding(String name) implements FormattedText {
        @Override public <T> Optional<T> visit(ContentConsumer<T> out) {
            return out.accept(resolve(lookup(name)));
        }
        @Override public <T> Optional<T> visit(StyledContentConsumer<T> out,Style style) {
            return out.accept(style.withColor(KEY_COLOR),resolve(lookup(name)));
        }
    }

    /** Called only for our translations. Never interpret player-provided strings, item names or chat as tokens. */
    public static Consumer<FormattedText> decorate(String template,Consumer<FormattedText> out) {
        boolean hasToken = template.contains("{key:");
        return part -> {
            if (part instanceof Component component) {
                if (component.getContents() instanceof KeybindContents bind && component.getSiblings().isEmpty()) {
                    out.accept(new Binding(bind.getName()));
                } else out.accept(component);
                return;
            }
            if (!hasToken) {
                out.accept(part);
                return;
            }
            String text=part.getString();
            if (!text.contains("{key:") || !template.contains(text)) {
                out.accept(part);
                return;
            }
            Matcher matcher=TOKEN.matcher(text);
            int from=0;
            while(matcher.find()) {
                if (matcher.start()>from) out.accept(FormattedText.of(text.substring(from,matcher.start())));
                String name=matcher.group(1);
                out.accept(name.startsWith("key.") ? new Binding(name) : fixed(name));
                from=matcher.end();
            }
            if (from==0) out.accept(part);
            else if (from<text.length()) out.accept(FormattedText.of(text.substring(from)));
        };
    }
}
