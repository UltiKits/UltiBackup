package com.ultikits.plugins.backup.text;

import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

public final class ConsoleText {
    private ConsoleText() {
    }

    public static String render(Messages messages, String path, Arg... arguments) {
        return PlainTextComponentSerializer.plainText()
                .serialize(messages.render(messages.key(path), Audience.empty(), arguments));
    }
}
