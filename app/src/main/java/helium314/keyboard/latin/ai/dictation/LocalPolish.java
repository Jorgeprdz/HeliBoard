// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.dictation;

import java.util.regex.Pattern;

/** Conservative text-only pass over final device recognition. No command execution. */
public final class LocalPolish {
    private LocalPolish() {}
    private static final Pattern HESITATION = Pattern.compile("(?i)^(?:(?:eh+|umm+|uh+|mmm+)[, ]+)+");
    private static final String DAY = "(?:lunes|martes|miércoles|jueves|viernes|sábado|domingo|Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday)";
    private static final String REPAIR = " *,? +(?:perdón|quise decir|I mean|sorry|no,) *,? +";
    private static final Pattern DAY_REPAIR = Pattern.compile("(?iu)\\b" + DAY + REPAIR + "(?:el +)?(" + DAY + ")\\b");
    private static final Pattern NUMBER_REPAIR = Pattern.compile("(?i)(?<![\\w.:/-])\\d{1,4}" + REPAIR + "(\\d{1,4})(?![\\w:/-]|[.,]\\d)");

    public static String apply(String raw, boolean sentenceStart) {
        if (raw == null || raw.length() > 4096 || raw.contains("@") || raw.contains("://")) return raw;
        String text = HESITATION.matcher(raw.trim()).replaceFirst("");
        if (text.isEmpty() || text.matches("(?i)mmm+|eh+|umm+|uh+")) return raw;
        text = DAY_REPAIR.matcher(text).replaceAll("$1");
        text = NUMBER_REPAIR.matcher(text).replaceAll("$1");
        if (sentenceStart) {
            if (Character.isLowerCase(text.charAt(0)) && (text.length()==1 || !Character.isUpperCase(text.charAt(1))))
                text = Character.toUpperCase(text.charAt(0)) + text.substring(1);
            if (Character.isLetterOrDigit(text.charAt(text.length()-1))) text += ".";
        }
        return text;
    }
}
