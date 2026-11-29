package fr.a21assistant.engine;

import java.util.List;

/** Mémoire de l'assistant (memoryaicm sur Android). */
public interface MemoryStore {
    /** @return un résumé de ce qui a été enregistré. */
    String remember(String text) throws Exception;

    List<String> recall(String query) throws Exception;

    /** @return un résumé de ce qui a été oublié. */
    String forget(String query) throws Exception;
}
