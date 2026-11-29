package fr.a21assistant;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

import fr.a21assistant.engine.LocalLlamaModel;
import fr.a21assistant.engine.ModelInterpreter;

/**
 * Modèle Qwen embarqué : choix automatique selon la mémoire du téléphone,
 * téléchargement unique (ou import d'un fichier), chargement et préchauffage.
 * Une fois installé, tout fonctionne hors ligne.
 */
final class LocalModelManager {
    enum State { ABSENT, TELECHARGEMENT, CHARGEMENT, PRET, ERREUR, NON_PRIS_EN_CHARGE }

    /** Modèles proposés (quantification Q4_K_M, fichiers GGUF publiés par Unsloth sur Hugging Face). */
    static final class Entry {
        final String id, label, file, url, size, license;
        final long minRamBytes;
        Entry(String id, String label, String file, String url, String size, String license, long minRamBytes) {
            this.id = id; this.label = label; this.file = file; this.url = url; this.size = size;
            this.license = license; this.minRamBytes = minRamBytes;
        }
    }

    private static String hf(String repo, String file) {
        return "https://huggingface.co/" + repo + "/resolve/main/" + file;
    }

    static final Entry QWEN35_08B = new Entry("qwen3.5-0.8b", "Qwen 3.5 · 0,8 milliard (rapide)",
            "Qwen3.5-0.8B-Q4_K_M.gguf", hf("unsloth/Qwen3.5-0.8B-GGUF", "Qwen3.5-0.8B-Q4_K_M.gguf"),
            "533 Mo", "Apache 2.0", 0L);
    static final Entry QWEN35_2B = new Entry("qwen3.5-2b", "Qwen 3.5 · 2 milliards (équilibré)",
            "Qwen3.5-2B-Q4_K_M.gguf", hf("unsloth/Qwen3.5-2B-GGUF", "Qwen3.5-2B-Q4_K_M.gguf"),
            "1,3 Go", "Apache 2.0", 5_200_000_000L);
    static final Entry QWEN35_4B = new Entry("qwen3.5-4b", "Qwen 3.5 · 4 milliards (le plus performant)",
            "Qwen3.5-4B-Q4_K_M.gguf", hf("unsloth/Qwen3.5-4B-GGUF", "Qwen3.5-4B-Q4_K_M.gguf"),
            "2,7 Go", "Apache 2.0", 7_000_000_000L);
    static final Entry PHI4_MINI = new Entry("phi-4-mini", "Phi-4-mini · 3,8 milliards (Microsoft)",
            "Phi-4-mini-instruct-Q4_K_M.gguf", hf("unsloth/Phi-4-mini-instruct-GGUF", "Phi-4-mini-instruct-Q4_K_M.gguf"),
            "2,5 Go", "MIT", 7_000_000_000L);

    /** Du plus léger au plus performant. */
    static final Entry[] CATALOGUE = {QWEN35_08B, QWEN35_2B, QWEN35_4B, PHI4_MINI};

    interface Listener {
        void onChange(State state, String message, int percent);
    }

    private final Context app;
    private final A21Core core;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancel = new AtomicBoolean(false);
    private volatile State state = State.ABSENT;
    private volatile String message = "Aucun modèle installé.";
    private volatile int percent = -1;
    private volatile Listener listener;
    private LocalLlamaModel model;

    LocalModelManager(Context app, A21Core core, SharedPreferences prefs) {
        this.app = app;
        this.core = core;
        this.prefs = prefs;
    }

    State state() { return state; }
    String message() { return message; }
    int percent() { return percent; }
    void setListener(Listener l) { listener = l; if (l != null) l.onChange(state, message, percent); }

    // ------------------------------------------------------------------ stockage (téléphone ou carte SD)

    File internalDir() {
        File d = new File(app.getFilesDir(), "modeles");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /**
     * Dossier de l'application sur la carte SD amovible, ou null s'il n'y en a pas.
     * Aucune permission nécessaire (dossier privé de l'application, supprimé à la désinstallation).
     */
    File sdCardDir() {
        File[] dirs = app.getExternalFilesDirs(null);
        for (File d : dirs) {
            if (d == null) continue;
            try {
                if (Environment.isExternalStorageRemovable(d)
                        && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(d))) {
                    File m = new File(d, "modeles");
                    if (!m.isDirectory()) m.mkdirs();
                    return m.isDirectory() ? m : null;
                }
            } catch (IllegalArgumentException ignored) { }
        }
        return null;
    }

    boolean hasSdCard() { return sdCardDir() != null; }

    /** Réglage automatique : carte SD si elle est présente, sauf choix contraire. */
    boolean wantsSdCard() { return prefs.getBoolean("store_on_sd", true); }

    void setWantsSdCard(boolean on) { prefs.edit().putBoolean("store_on_sd", on).apply(); }

    /** Dossier où ranger un nouveau modèle. */
    File dir() {
        File sd = wantsSdCard() ? sdCardDir() : null;
        return sd != null ? sd : internalDir();
    }

    boolean isOnSdCard(File f) {
        File sd = sdCardDir();
        return f != null && sd != null && f.getAbsolutePath().startsWith(sd.getAbsolutePath());
    }

    /** « Carte SD (12,3 Go libres) » ou « Mémoire du téléphone (…) ». */
    String storageLabel(File d) {
        String where = isOnSdCard(new File(d, "x")) ? "Carte SD" : "Mémoire du téléphone";
        return String.format(java.util.Locale.FRANCE, "%s (%.1f Go libres)", where, d.getUsableSpace() / 1e9);
    }

    /** Fichier du modèle choisi, s'il est présent. */
    File installedFile() {
        String path = prefs.getString("local_path", "");
        if (!path.isEmpty()) {
            File f = new File(path);
            return f.isFile() ? f : null;
        }
        String name = prefs.getString("local_file", "");  // anciennes versions : stockage interne
        File f = name.isEmpty() ? null : new File(internalDir(), name);
        return f != null && f.isFile() ? f : null;
    }

    /** Le modèle a été installé sur une carte SD qui n'est plus accessible. */
    boolean installedOnMissingCard() {
        String path = prefs.getString("local_path", "");
        return !path.isEmpty() && !new File(path).isFile() && !path.startsWith(app.getFilesDir().getAbsolutePath());
    }

    String installedLabel() {
        return prefs.getString("local_label", "Modèle local");
    }

    long totalRam() {
        ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        return mi.totalMem;
    }

    boolean fits(Entry e) { return totalRam() >= e.minRamBytes; }

    /** Choix automatique : le Qwen 3.5 le plus performant que la mémoire du téléphone supporte. */
    Entry recommended() {
        long ram = totalRam();
        if (ram >= QWEN35_4B.minRamBytes) return QWEN35_4B;
        if (ram >= QWEN35_2B.minRamBytes) return QWEN35_2B;
        return QWEN35_08B;
    }

    /** Nombre de cœurs utilisés, réglé automatiquement. */
    static int threads() {
        int n = Runtime.getRuntime().availableProcessors();
        return n >= 8 ? 4 : Math.max(1, Math.min(4, n - 1));
    }

    boolean onMeteredNetwork() {
        ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        return cm != null && cm.isActiveNetworkMetered();
    }

    /** Charge le modèle installé (en arrière-plan) puis l'active dans le moteur. */
    void loadInstalled() {
        File f = installedFile();
        if (f == null) {
            set(State.ABSENT, installedOnMissingCard()
                    ? "Le modèle est sur la carte SD, qui n'est pas accessible. Remets-la pour le retrouver."
                    : "Aucun modèle installé.", -1);
            return;
        }
        if (state == State.CHARGEMENT || state == State.PRET || state == State.TELECHARGEMENT) return;
        set(State.CHARGEMENT, "Chargement de " + installedLabel() + "…", -1);
        new Thread(() -> {
            try {
                LocalLlamaModel.loadNative(app.getApplicationInfo().nativeLibraryDir);
            } catch (Throwable e) {
                set(State.NON_PRIS_EN_CHARGE, "Ce téléphone ne peut pas faire tourner le modèle (processeur 64 bits requis).", -1);
                return;
            }
            try {
                LocalLlamaModel m = new LocalLlamaModel(f, installedLabel(), 2048, threads(), 160);
                set(State.CHARGEMENT, "Préparation de " + installedLabel() + " (une fois par lancement)…", -1);
                m.warmUp(new ModelInterpreter(m, prefs.getBoolean("conversation", true)).systemPrompt(core.engine.registry()));
                synchronized (this) {
                    if (model != null) model.close();
                    model = m;
                }
                core.useLocalModel(m);
                set(State.PRET, installedLabel() + " actif, hors ligne.", -1);
            } catch (Throwable e) {
                set(State.ERREUR, "Le modèle n'a pas pu être chargé : " + e.getMessage(), -1);
            }
        }, "a21-modele").start();
    }

    /** Téléchargement unique, avec reprise si interrompu. */
    void download(Entry e) {
        if (state == State.TELECHARGEMENT) return;
        cancel.set(false);
        set(State.TELECHARGEMENT, "Téléchargement de " + e.label + "…", 0);
        new Thread(() -> {
            File part = new File(dir(), e.file + ".part");
            File target = new File(dir(), e.file);
            HttpURLConnection c = null;
            try {
                long have = part.isFile() ? part.length() : 0;
                c = (HttpURLConnection) new URL(e.url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
                int code = c.getResponseCode();
                if (code == 200) have = 0;
                else if (code != 206) throw new IllegalStateException("le serveur a répondu " + code);
                long total = have + c.getContentLengthLong();
                long need = total - have + 50_000_000L;
                if (c.getContentLengthLong() > 0 && part.getParentFile().getUsableSpace() < need) {
                    throw new IllegalStateException("pas assez de place : il faut " + (need / 1_000_000)
                            + " Mo libres sur " + storageLabel(part.getParentFile()));
                }
                try (InputStream in = c.getInputStream(); RandomAccessFile out = new RandomAccessFile(part, "rw")) {
                    out.setLength(have);
                    out.seek(have);
                    byte[] buf = new byte[256 * 1024];
                    long done = have;
                    int lastPct = -1;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancel.get()) throw new InterruptedException("téléchargement mis en pause");
                        out.write(buf, 0, n);
                        done += n;
                        int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        if (pct != lastPct) {
                            lastPct = pct;
                            set(State.TELECHARGEMENT, "Téléchargement de " + e.label + " : "
                                    + (done / 1_000_000) + " / " + (total / 1_000_000) + " Mo", pct);
                        }
                    }
                }
                if (!isGguf(part)) {
                    part.delete();
                    throw new IllegalStateException("le fichier reçu n'est pas un modèle GGUF");
                }
                if (target.exists()) target.delete();
                if (!part.renameTo(target)) throw new IllegalStateException("enregistrement impossible");
                install(target, e.label);
            } catch (InterruptedException ie) {
                set(State.ABSENT, "Téléchargement en pause : il reprendra où il s'est arrêté.", -1);
            } catch (Exception ex) {
                set(State.ERREUR, "Téléchargement interrompu : " + ex.getMessage() + ". Il reprendra où il s'est arrêté.", -1);
            } finally {
                if (c != null) c.disconnect();
            }
        }, "a21-telechargement").start();
    }

    void cancelDownload() { cancel.set(true); }

    /** Import d'un fichier GGUF déjà présent sur le téléphone : aucun réseau. */
    void importFrom(Uri uri, String displayName) {
        set(State.CHARGEMENT, "Copie du modèle dans A21…", -1);
        new Thread(() -> {
            String name = displayName != null && displayName.toLowerCase().endsWith(".gguf")
                    ? displayName.replaceAll("[^A-Za-z0-9._-]", "_") : "modele-importe.gguf";
            File target = new File(dir(), name);
            try (InputStream in = app.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(target)) {
                if (in == null) throw new IllegalStateException("fichier illisible");
                byte[] buf = new byte[256 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (Exception e) {
                target.delete();
                set(State.ERREUR, "Import impossible : " + e.getMessage(), -1);
                return;
            }
            if (!isGguf(target)) {
                target.delete();
                set(State.ERREUR, "Ce fichier n'est pas un modèle GGUF.", -1);
                return;
            }
            install(target, name.replace(".gguf", ""));
        }, "a21-import").start();
    }

    private void install(File f, String label) {
        prefs.edit().putString("local_path", f.getAbsolutePath()).putString("local_file", f.getName())
                .putString("local_label", label).apply();
        state = State.ABSENT;
        loadInstalled();
    }

    /** Désactive le modèle (le fichier reste, pour le réactiver sans retélécharger). */
    void unload() {
        core.useLocalModel(null);
        synchronized (this) {
            if (model != null) model.close();
            model = null;
        }
        set(installedFile() == null ? State.ABSENT : State.ERREUR, "Modèle désactivé : commandes locales seulement.", -1);
    }

    /** Déplace le modèle installé vers la carte SD (true) ou la mémoire du téléphone (false). */
    void moveInstalled(boolean toSd) {
        File from = installedFile();
        File destDir = toSd ? sdCardDir() : internalDir();
        if (from == null || destDir == null || isOnSdCard(from) == toSd) return;
        if (state == State.TELECHARGEMENT || state == State.CHARGEMENT) return;
        unload();
        set(State.CHARGEMENT, "Déplacement du modèle vers " + (toSd ? "la carte SD" : "le téléphone") + "…", -1);
        new Thread(() -> {
            File to = new File(destDir, from.getName());
            try {
                if (destDir.getUsableSpace() < from.length() + 50_000_000L) {
                    throw new IllegalStateException("pas assez de place sur " + storageLabel(destDir));
                }
                try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
                    byte[] buf = new byte[1024 * 1024];
                    long done = 0;
                    int n, lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        int pct = (int) (done * 100 / Math.max(1, from.length()));
                        if (pct != lastPct) {
                            lastPct = pct;
                            set(State.CHARGEMENT, "Déplacement du modèle : " + pct + " %", pct);
                        }
                    }
                }
                if (to.length() != from.length() || !isGguf(to)) throw new IllegalStateException("copie incomplète");
                prefs.edit().putString("local_path", to.getAbsolutePath()).apply();
                from.delete();
                state = State.ABSENT;
                loadInstalled();
            } catch (Exception e) {
                to.delete();
                state = State.ABSENT;
                set(State.ERREUR, "Déplacement impossible : " + e.getMessage() + ". Le modèle reste à son ancienne place.", -1);
            }
        }, "a21-deplacement").start();
    }

    static boolean isGguf(File f) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] magic = new byte[4];
            return in.read(magic) == 4 && magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F';
        } catch (Exception e) {
            return false;
        }
    }

    private void set(State s, String m, int p) {
        state = s;
        message = m;
        percent = p;
        Listener l = listener;
        if (l != null) ui.post(() -> l.onChange(s, m, p));
    }
}
