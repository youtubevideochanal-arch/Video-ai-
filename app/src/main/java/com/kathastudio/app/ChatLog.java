package com.kathastudio.app;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The chat history, kept on disk so it survives closing the app. */
final class ChatLog {
    static final class Message {
        final boolean mine;
        final String text;
        Message(boolean mine, String text) { this.mine = mine; this.text = text; }
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "chat.txt"); }

    static synchronized void add(Context c, boolean mine, String text) {
        List<Message> all = all(c);
        all.add(new Message(mine, text));
        StringBuilder b = new StringBuilder();
        for (int i = Math.max(0, all.size() - 60); i < all.size(); i++)
            b.append(all.get(i).mine ? 'U' : 'A').append(all.get(i).text.replace('\n', '\u0001')).append('\n');
        try {
            Files2.write(file(c), b.toString());
        } catch (IOException ignored) {
            // The history is only for display; a full disk is reported by the job itself.
        }
    }

    static synchronized List<Message> all(Context c) {
        List<Message> out = new ArrayList<>();
        if (!file(c).exists()) return out;
        try {
            for (String line : Files2.read(file(c)).split("\n"))
                if (!line.isEmpty()) out.add(new Message(line.charAt(0) == 'U', line.substring(1).replace('\u0001', '\n')));
        } catch (IOException ignored) {
            out.clear();
        }
        return out;
    }
}
