package fr.a21assistant;

import com.chaquo.python.PyObject;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import fr.a21assistant.engine.MemoryStore;

/** Mémoire memoryaicm (Python embarqué via Chaquopy), stockée dans l'espace privé de l'application. */
final class PythonMemoryStore implements MemoryStore {
    private final PyObject bridge;

    PythonMemoryStore(PyObject bridge) {
        this.bridge = bridge;
    }

    @Override public String remember(String text) throws Exception {
        JSONObject o = new JSONObject(bridge.callAttr("remember", text).toString());
        return o.optString("summary", "souvenir enregistré");
    }

    @Override public List<String> recall(String query) throws Exception {
        JSONObject o = new JSONObject(bridge.callAttr("recall", query).toString());
        List<String> out = new ArrayList<>();
        add(out, o.optJSONArray("notes"));
        add(out, o.optJSONArray("preferences"));
        return out;
    }

    @Override public String forget(String query) throws Exception {
        JSONObject o = new JSONObject(bridge.callAttr("forget", query).toString());
        return o.optString("summary", "demande d'oubli traitée");
    }

    private static void add(List<String> out, JSONArray items) {
        if (items == null) return;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String t = item.optString("text", "").trim();
            if (!t.isEmpty()) out.add(t);
        }
    }
}
