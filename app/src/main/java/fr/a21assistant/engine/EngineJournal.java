package fr.a21assistant.engine;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/** Journal local et borné de chaque étape du pipeline (rien n'est envoyé à l'extérieur). */
public final class EngineJournal {
    public static final class Entry {
        public final long time;
        public final String stage;
        public final String detail;

        Entry(long time, String stage, String detail) {
            this.time = time;
            this.stage = stage;
            this.detail = detail;
        }

        @Override public String toString() {
            return new SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(new Date(time)) + "  " + stage + "  " + detail;
        }
    }

    public interface Listener {
        void onEntry(Entry entry);
    }

    private final int capacity;
    private final Deque<Entry> entries = new ArrayDeque<>();
    private Listener listener;

    public EngineJournal(int capacity) {
        this.capacity = capacity;
    }

    public synchronized void setListener(Listener l) { this.listener = l; }

    public synchronized void add(long time, String stage, String detail) {
        Entry e = new Entry(time, stage, detail);
        entries.addLast(e);
        while (entries.size() > capacity) entries.removeFirst();
        if (listener != null) listener.onEntry(e);
    }

    public synchronized List<Entry> entries() { return new ArrayList<>(entries); }

    public synchronized List<String> stages() {
        List<String> out = new ArrayList<>();
        for (Entry e : entries) out.add(e.stage);
        return out;
    }

    public synchronized void clear() { entries.clear(); }
}
