package fr.a21assistant.engine;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * Modèle exécuté DANS le téléphone avec llama.cpp (bibliothèque native « a21llama »).
 * Aucun serveur : le fichier GGUF (Qwen 3.5, Phi-4-mini…) est lu localement, avec
 * le format de conversation enregistré dans le modèle.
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

    /** Met en forme selon le format de conversation propre au modèle (Qwen, Phi-4…). */
    private byte[] format(String system, String user, boolean addAssistant) {
        return nativeFormat(handle, system.getBytes(StandardCharsets.UTF_8),
                user == null ? null : user.getBytes(StandardCharsets.UTF_8), addAssistant);
    }

    @Override public synchronized String complete(String system, String user, String grammar) throws Exception {
        if (handle == 0) throw new IllegalStateException("modèle fermé");
        byte[] out = nativeComplete(handle, format(system, user, true), grammar == null ? "" : grammar, maxTokens, false);
        return new String(out, StandardCharsets.UTF_8);
    }

    @Override public String complete(String system, String user, boolean jsonOnly) throws Exception {
        return complete(system, user, (String) null);
    }

    /**
     * Précalcule les instructions et garde un instantané de l'état : chaque demande
     * suivante ne traite plus que la phrase de l'utilisateur (y compris pour Qwen 3.5).
     */
    public synchronized void warmUp(String system) throws Exception {
        if (handle == 0) return;
        nativeComplete(handle, format(system, null, false), "", 0, true);
    }

    /** Nombre de jetons du prompt recalculés à la dernière demande (diagnostic, tests). */
    public synchronized int lastPromptDecoded() {
        return handle == 0 ? -1 : nativeLastPromptDecoded(handle);
    }

    public synchronized void close() {
        if (handle != 0) {
            nativeFree(handle);
            handle = 0;
        }
    }

    private static native void nativeInit(String libDir);
    private static native long nativeLoad(String path, int nCtx, int nThreads);
    private static native byte[] nativeFormat(long handle, byte[] system, byte[] user, boolean addAssistant);
    private static native byte[] nativeComplete(long handle, byte[] prompt, String grammar, int maxTokens, boolean saveSnapshot);
    private static native int nativeLastPromptDecoded(long handle);
    private static native void nativeFree(long handle);
}
