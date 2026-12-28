package org.offlineconnect;

import java.nio.charset.StandardCharsets;

/** Shared checks for the composer. Never normalize or trim a nonempty message. */
final class ChatText {
    private ChatText() {}
    static boolean hasContent(String value) {
        if (value == null) return false;
        for (int i=0;i<value.length();) {
            int cp=value.codePointAt(i);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp) && Character.getType(cp)!=Character.FORMAT) return true;
            i+=Character.charCount(cp);
        }
        return false;
    }
    static boolean fits(String value) {
        return value!=null && value.getBytes(StandardCharsets.UTF_8).length<=SecureChannel.MAX_TEXT;
    }
}
