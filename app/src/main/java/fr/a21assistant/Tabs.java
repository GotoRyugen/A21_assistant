package fr.a21assistant;

import android.app.Activity;
import android.content.Intent;
import android.widget.LinearLayout;

/**
 * Les trois onglets d'A21, les mêmes sur chaque écran principal : A21 (l'assistant du téléphone, avec la montre
 * et les lunettes) puis Echos et Seraya (le PC, par le pont), qui portent les mêmes noms et les mêmes teintes
 * que les onglets de la fenêtre Echos du PC.
 */
final class Tabs {
    static final int A21 = 0;
    static final int ECHOS = 1;
    static final int SERAYA = 2;

    private static final String[] LABELS = {"A21", "Echos", "Seraya"};
    private static final int[] TINTS = {Ui.ACCENT, Ui.ACCENT, Ui.ROSE};

    private Tabs() {
    }

    static LinearLayout bar(Activity activity, int current) {
        return Ui.segments(activity, LABELS, TINTS, current, index -> go(activity, current, index));
    }

    /** L'accueil reste dessous : un onglet s'ouvre par-dessus, et le suivant le remplace. « Retour » ramène à A21. */
    private static void go(Activity activity, int current, int target) {
        if (target == current) return;
        boolean home = activity instanceof MainActivity;
        if (target != A21) {
            Class<?> screen = target == ECHOS ? EchosActivity.class : SerayaActivity.class;
            activity.startActivity(new Intent(activity, screen));
        }
        if (!home) activity.finish();
        activity.overridePendingTransition(0, 0);
    }
}
