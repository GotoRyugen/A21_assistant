package fr.a21assistant.engine;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * Modèle exécuté DANS le téléphone avec llama.cpp (bibliothèque native « a21llama »).
 * Aucun serveur : le fichier GGUF (Qwen…) est lu localement.
 *
 * Le début du prompt (instructions + catalogue) reste en mémoire entre deux demandes :
 * seule la phrase de l'utilisateur est recalculée, ce qui rend la réponse rapide.
 */
public final class LocalLlamaModel implements ConstrainedLanguageModel {
    private static boolean loaded;

    private final String name;
    private final int maxTokens;
    private long handle;

    /**
     * @param libDir dossier des bibliothèques natives (variantes processeur de ggml).
     */
    public static synchronized void loadNative(String libDir) {
        if (loaded) return;
        System.loadLibrary("a21llama");
        nativeInit(libDir == null ? "" : libDir);
        loaded = true;
    }

    public static synchronized boolean isNativeLoaded() { return loaded; }

    public LocalLlamaModel(File gguf, String name, int contextSize, int threads, int maxTokens) {
        if (!loaded) throw new IllegalStateException("moteur natif non chargé");
        if (!gguf.isFile()) throw new IllegalArgumentException("fichier du modèle introuvable");
        this.name = name;
        this.maxTokens = maxTokens;
        this.handle = nativeLoad(gguf.getAbsolutePath(), contextSize, threads);
        if (handle == 0) throw new IllegalStateException("impossible de charger le modèle");
    }

    @Override public String name() { return name; }

    /** Format de conversation ChatML (Qwen 2.5 et Qwen 3). */
    static String chatml(String system, String user) {
        return "<|im_start|>system\n" + system + "<|im_end|>\n"
                + "<|im_start|>user\n" + user + "<|im_end|>\n"
                + "<|im_start|>assistant\n";
    }

    @Override public synchronized String complete(String system, String user, String grammar) throws Exception {
        if (handle == 0) throw new IllegalStateException("modèle fermé");
        byte[] out = nativeComplete(handle, chatml(system, user).getBytes(StandardCharsets.UTF_8),
                grammar == null ? "" : grammar, maxTokens);
        return new String(out, StandardCharsets.UTF_8);
    }

    @Override public String complete(String system, String user, boolean jsonOnly) throws Exception {
        return complete(system, user, (String) null);
    }

    /** Précalcule le début du prompt pour que la première vraie demande soit rapide. */
    public synchronized void warmUp(String system) throws Exception {
        if (handle == 0) return;
        nativeComplete(handle, ("<|im_start|>system\n" + system + "<|im_end|>\n").getBytes(StandardCharsets.UTF_8), "", 0);
    }

    public synchronized void close() {
        if (handle != 0) {
            nativeFree(handle);
            handle = 0;
        }
    }

    private static native void nativeInit(String libDir);
    private static native long nativeLoad(String path, int nCtx, int nThreads);
    private static native byte[] nativeComplete(long handle, byte[] prompt, String grammar, int maxTokens);
    private static native void nativeFree(long handle);
}
