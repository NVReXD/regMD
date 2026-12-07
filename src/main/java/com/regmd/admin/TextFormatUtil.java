package com.regmd.admin;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.Locale;

/**
 * Formats prefixes (&-codes) and nick colors (named ChatFormatting or #RRGGBB hex).
 */
public final class TextFormatUtil {
    private TextFormatUtil() {
    }

    public static Component parseLegacyColors(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        MutableComponent result = Component.empty();
        Style currentStyle = Style.EMPTY;
        StringBuilder buffer = new StringBuilder();

        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < raw.length()) {
                ChatFormatting fmt = ChatFormatting.getByCode(raw.charAt(i + 1));
                if (fmt != null) {
                    if (!buffer.isEmpty()) {
                        result.append(Component.literal(buffer.toString()).withStyle(currentStyle));
                        buffer.setLength(0);
                    }
                    if (fmt == ChatFormatting.RESET) {
                        currentStyle = Style.EMPTY;
                    } else if (fmt.isFormat()) {
                        currentStyle = currentStyle.applyFormat(fmt);
                    } else {
                        currentStyle = Style.EMPTY.withColor(fmt);
                    }
                    i++;
                    continue;
                }
            }
            buffer.append(c);
        }
        if (!buffer.isEmpty()) {
            result.append(Component.literal(buffer.toString()).withStyle(currentStyle));
        }
        return result;
    }

    public static Style parseNickColorStyle(String colorSpec) {
        if (colorSpec == null || colorSpec.isBlank()) {
            return Style.EMPTY;
        }
        String trimmed = colorSpec.trim();
        if (trimmed.startsWith("#") && trimmed.length() == 7) {
            try {
                int rgb = Integer.parseInt(trimmed.substring(1), 16);
                return Style.EMPTY.withColor(TextColor.fromRgb(rgb));
            } catch (NumberFormatException ignored) {
                return Style.EMPTY;
            }
        }
        ChatFormatting byName = ChatFormatting.getByName(trimmed.toLowerCase(Locale.ROOT));
        if (byName != null && byName.isColor()) {
            return Style.EMPTY.withColor(byName);
        }
        return Style.EMPTY;
    }

    public static Component formatDisplayName(String playerName, String prefix, String nickColor, boolean showVanishTag) {
        MutableComponent out = Component.empty();
        if (showVanishTag) {
            out.append(Component.literal("[V] ").withStyle(ChatFormatting.GRAY));
        }
        if (prefix != null && !prefix.isEmpty()) {
            out.append(parseLegacyColors(prefix));
            if (!prefix.endsWith(" ")) {
                out.append(Component.literal(" "));
            }
        }
        out.append(Component.literal(playerName).withStyle(parseNickColorStyle(nickColor)));
        return out;
    }
}
