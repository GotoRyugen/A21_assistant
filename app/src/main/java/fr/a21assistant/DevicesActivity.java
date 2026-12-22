package fr.a21assistant;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import fr.a21assistant.devices.DeviceKind;
import fr.a21assistant.devices.DeviceRecognizer;
import fr.a21assistant.devices.DeviceSheet;
import fr.a21assistant.devices.MoyoungFrame;

/**
 * Appareils : A21 cherche la montre et les lunettes en Bluetooth basse consommation,
 * s'y connecte lui-même (sans leur appli d'origine) et lit leur état.
 *
 * Cette version ne fait que LIRE : services, fabricant, logiciel interne, batterie.
 * Elle n'écrit rien vers les appareils et ne les associe pas au téléphone. Tout est inscrit dans le journal Android
 * sous l'étiquette « A21Appareils », pour préparer l'étape suivante.
 */
@SuppressLint("MissingPermission")
public class DevicesActivity extends Activity {
    private static final String TAG = "A21Appareils";
    static final String PREFS = "a21_devices";
    private static final int PERMISSION_REQUEST = 21;
    private static final long SCAN_MS = 12_000;
    private static final long SESSION_TIMEOUT_MS = 20_000;
    private static final String ONE_APP_HINT =
            "Un appareil ne parle qu'à une appli à la fois : s'il ne répond pas, ferme son appli d'origine "
                    + "(Da Fit, HeyCyan), puis relance la recherche.";

    private static final UUID MANUFACTURER = uuid16(0x2A29);
    private static final UUID MODEL = uuid16(0x2A24);
    private static final UUID FIRMWARE = uuid16(0x2A26);
    private static final UUID HARDWARE = uuid16(0x2A27);
    private static final UUID SOFTWARE = uuid16(0x2A28);
    private static final UUID BATTERY = uuid16(0x2A19);

    /** Un appareil vu pendant la recherche, ou déjà associé au téléphone. */
    private static final class Found {
        final BluetoothDevice device;
        String name = "";
        int rssi = Integer.MIN_VALUE;
        DeviceKind kind = DeviceKind.OTHER;
        /** Déjà associé au téléphone (liste Bluetooth d'Android). */
        boolean bonded;
        /** Réellement entendu pendant cette recherche : lui seul répondra à une connexion. */
        boolean seen;
        /** Indice affiché sous le nom, par exemple « adresse voisine de ZL54CJ ». */
        String hint = "";

        Found(BluetoothDevice device) { this.device = device; }
    }

    /** Nombre maximal d'appareils sans nom affichés (les plus proches d'abord). */
    private static final int MAX_UNNAMED_ROWS = 6;
    private static final String NOT_SEEN_HINT =
            "Cet appareil n'a pas été entendu pendant la recherche : il est éteint, en veille, trop loin, "
                    + "ou tenu par une autre appli. Allume-le, pose-le près du téléphone, puis cherche de nouveau.";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Found> found = new LinkedHashMap<>();
    private final ArrayDeque<BluetoothGattCharacteristic> toRead = new ArrayDeque<>();

    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private boolean scanning;
    private boolean renderPending;
    private BluetoothGatt gatt;
    private DeviceSheet sheet;
    /** L'appareil en cours de connexion, et le numéro de l'essai (un second essai est fait s'il a été entendu). */
    private Found current;
    private int attempt;
    /** Numéro de la connexion en cours : les réponses d'une connexion précédente sont ignorées. */
    private int session;
    private int finishedSession = -1;

    private TextView saved;
    private TextView status;
    private TextView sheetText;
    private LinearLayout list;
    private LinearLayout sheetCard;
    private Button scanButton;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(18), dp(16), dp(32));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = Ui.round(this, "←", Ui.SURFACE2, Ui.TEXT, 44);
        back.setContentDescription("Retour");
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = Ui.bold(this, "Appareils", 24, Ui.TEXT);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        page.addView(header);

        LinearLayout mine = Ui.card(this);
        mine.addView(Ui.bold(this, "Mes appareils", 18, Ui.TEXT));
        saved = Ui.text(this, savedSummary(this), 14, Ui.MUTED);
        saved.setPadding(0, dp(6), 0, 0);
        mine.addView(saved);
        Button forget = Ui.button(this, "Oublier mes appareils", false);
        forget.setOnClickListener(v -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().apply();
            saved.setText(savedSummary(this));
        });
        mine.addView(forget, Ui.matchWrap(this, 10));
        page.addView(mine, Ui.matchWrap(this, 18));

        LinearLayout search = Ui.card(this);
        search.addView(Ui.bold(this, "Chercher", 18, Ui.TEXT));
        status = Ui.text(this, "A21 cherche la montre et les lunettes, s'y connecte et lit leur état. "
                + "Il ne leur envoie rien.", 14, Ui.MUTED);
        status.setPadding(0, dp(6), 0, 0);
        search.addView(status);
        scanButton = Ui.button(this, "Chercher mes appareils", true);
        scanButton.setOnClickListener(v -> startScan());
        search.addView(scanButton, Ui.matchWrap(this, 12));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        search.addView(list, Ui.matchWrap(this, 6));
        TextView hint = Ui.text(this, ONE_APP_HINT, 12, Ui.MUTED);
        hint.setPadding(0, dp(12), 0, 0);
        search.addView(hint);
        page.addView(search, Ui.matchWrap(this, 14));

        sheetCard = Ui.card(this);
        sheetCard.addView(Ui.bold(this, "Ce qu'A21 a lu", 18, Ui.TEXT));
        sheetText = Ui.text(this, "", 14, Ui.TEXT);
        sheetText.setPadding(0, dp(6), 0, 0);
        sheetText.setTextIsSelectable(true);
        sheetCard.addView(sheetText);
        Button isWatch = Ui.button(this, "C'est ma montre", true);
        isWatch.setOnClickListener(v -> remember(DeviceKind.WATCH));
        sheetCard.addView(isWatch, Ui.matchWrap(this, 12));
        Button isGlasses = Ui.button(this, "Ce sont mes lunettes", false);
        isGlasses.setOnClickListener(v -> remember(DeviceKind.GLASSES));
        sheetCard.addView(isGlasses, Ui.matchWrap(this, 8));
        sheetCard.setVisibility(View.GONE);
        page.addView(sheetCard, Ui.matchWrap(this, 14));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onPause() {
        stopScan();
        super.onPause();
    }

    @Override protected void onDestroy() {
        session++;
        handler.removeCallbacksAndMessages(null);
        closeGatt();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ appareils retenus

    /** « Montre : … / Lunettes : … », pour cet écran et pour les Réglages. */
    static String savedSummary(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return "Montre : " + savedOne(p, "watch", "aucune pour l'instant")
                + "\nLunettes : " + savedOne(p, "glasses", "aucunes pour l'instant");
    }

    private static String savedOne(SharedPreferences p, String key, String none) {
        String address = p.getString(key + "_address", "");
        if (address.isEmpty()) return none;
        String name = p.getString(key + "_name", "");
        int battery = p.getInt(key + "_battery", -1);
        return (name.isEmpty() ? address : name + " (" + address + ")")
                + (battery < 0 ? "" : " · batterie " + battery + " % à la dernière lecture");
    }

    private void remember(DeviceKind kind) {
        if (sheet == null || sheet.address.isEmpty()) return;
        String key = kind == DeviceKind.WATCH ? "watch" : "glasses";
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(key + "_address", sheet.address)
                .putString(key + "_name", sheet.name)
                .putString(key + "_protocol", sheet.protocol())
                .putInt(key + "_battery", sheet.battery)
                .apply();
        saved.setText(savedSummary(this));
        setStatus(kind == DeviceKind.WATCH ? "Montre retenue : " + label(sheet.name, sheet.address) + "."
                : "Lunettes retenues : " + label(sheet.name, sheet.address) + ".", Ui.OK);
    }

    // ------------------------------------------------------------------ autorisations

    private String[] neededPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private boolean hasPermissions() {
        for (String p : neededPermissions()) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != PERMISSION_REQUEST) return;
        if (hasPermissions()) startScan();
        else setStatus("Sans cette autorisation, A21 ne peut pas chercher la montre ni les lunettes.", Ui.WARN);
    }

    // ------------------------------------------------------------------ recherche

    private void startScan() {
        if (scanning) return;
        if (!hasPermissions()) {
            requestPermissions(neededPermissions(), PERMISSION_REQUEST);
            return;
        }
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) {
            setStatus("Ce téléphone n'a pas de Bluetooth.", Ui.DANGER);
            return;
        }
        if (!adapter.isEnabled()) {
            setStatus("Le Bluetooth est éteint. Allume-le, puis relance la recherche.", Ui.WARN);
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            setStatus("La recherche Bluetooth n'est pas disponible pour l'instant.", Ui.WARN);
            return;
        }
        session++;
        closeGatt();
        found.clear();
        sheetCard.setVisibility(View.GONE);
        addBonded();
        try {
            scanner.startScan(scanCallback);
        } catch (SecurityException e) {
            setStatus("Autorisation Bluetooth refusée.", Ui.DANGER);
            return;
        }
        scanning = true;
        scanButton.setEnabled(false);
        scanButton.setText("Recherche en cours…");
        setStatus("Recherche des appareils proches (12 secondes)… Pose la montre et les lunettes près du téléphone.",
                Ui.ACCENT);
        Log.i(TAG, "recherche lancée");
        renderList();
        handler.postDelayed(stopScanLater, SCAN_MS);
    }

    private final Runnable stopScanLater = () -> {
        if (!scanning) return;
        stopScan();
        renderList();
        int heard = seenCount();
        setStatus(heard == 0 ? "Aucun appareil entendu. " + ONE_APP_HINT
                : "Recherche terminée : " + heard + " appareil(s) entendu(s). Touche-en un pour qu'A21 s'y connecte "
                        + "et lise son état.", heard == 0 ? Ui.WARN : Ui.MUTED);
    };

    private int seenCount() {
        int n = 0;
        for (Found f : found.values()) if (f.seen) n++;
        return n;
    }

    private void stopScan() {
        handler.removeCallbacks(stopScanLater);
        if (!scanning) return;
        scanning = false;
        try {
            if (scanner != null) scanner.stopScan(scanCallback);
        } catch (SecurityException | IllegalStateException ignored) {
            // Bluetooth éteint entre-temps : il n'y a plus rien à arrêter.
        }
        scanButton.setEnabled(true);
        scanButton.setText("Chercher de nouveau");
        Log.i(TAG, "recherche arrêtée : " + seenCount() + " appareil(s) entendu(s), "
                + (found.size() - seenCount()) + " associé(s) non entendu(s)");
    }

    /**
     * Les appareils déjà associés au téléphone. Ils sont rappelés à part : être associé ne veut pas dire
     * être joignable, et une montre associée pour les appels peut annoncer sa liaison de données autrement.
     */
    private void addBonded() {
        Set<BluetoothDevice> bonded;
        try {
            bonded = adapter.getBondedDevices();
        } catch (SecurityException e) {
            return;
        }
        if (bonded == null) return;
        for (BluetoothDevice d : bonded) {
            int type;
            try {
                type = d.getType();
            } catch (SecurityException e) {
                continue;
            }
            if (type != BluetoothDevice.DEVICE_TYPE_LE && type != BluetoothDevice.DEVICE_TYPE_DUAL) continue;
            Found f = new Found(d);
            f.bonded = true;
            String name = safeName(d);
            f.name = name == null ? "" : name;
            f.kind = DeviceRecognizer.kind(f.name, null);
            found.put(d.getAddress(), f);
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            handler.post(() -> onFound(result));
        }

        @Override public void onScanFailed(int errorCode) {
            handler.post(() -> {
                scanning = false;
                handler.removeCallbacks(stopScanLater);
                scanButton.setEnabled(true);
                scanButton.setText("Chercher de nouveau");
                setStatus("La recherche a échoué (code " + errorCode + ").", Ui.DANGER);
                Log.w(TAG, "recherche en échec, code " + errorCode);
            });
        }
    };

    private void onFound(ScanResult result) {
        if (!scanning || result == null || result.getDevice() == null) return;
        BluetoothDevice device = result.getDevice();
        String address = device.getAddress();
        ScanRecord record = result.getScanRecord();
        String name = record == null ? null : record.getDeviceName();
        if (name == null || name.isEmpty()) name = safeName(device);
        if (name == null) name = "";
        DeviceKind kind = DeviceRecognizer.kind(name, services16(record));

        Found f = found.get(address);
        if (f == null) {
            f = new Found(device);
            found.put(address, f);
        }
        boolean firstTime = !f.seen;
        f.seen = true;
        f.rssi = result.getRssi();
        if (!name.isEmpty()) f.name = name;
        if (kind != DeviceKind.OTHER) f.kind = kind;
        if (f.name.isEmpty() && f.hint.isEmpty()) {
            // Sans nom : une adresse voisine de celle d'un appareil associé désigne souvent le même objet,
            // qui annonce sa liaison de données à part de sa liaison audio.
            Found near = neighbour(address);
            if (near != null) {
                f.hint = "adresse voisine de " + near.name;
                if (f.kind == DeviceKind.OTHER) f.kind = near.kind;
            }
        }
        if (firstTime) {
            Log.i(TAG, "entendu : " + label(f.name, address) + " · " + f.kind.label
                    + (f.hint.isEmpty() ? "" : " · " + f.hint) + " · signal " + f.rssi + " · " + describe(record));
        }
        if (!renderPending) {
            renderPending = true;
            handler.postDelayed(() -> {
                renderPending = false;
                renderList();
            }, 400);
        }
    }

    /** Un appareil associé et nommé dont l'adresse ne diffère de celle-ci que par le dernier octet. */
    private Found neighbour(String address) {
        if (address == null || address.length() != 17) return null;
        String prefix = address.substring(0, 14);
        for (Found other : found.values()) {
            String a = other.device.getAddress();
            if (other.bonded && !other.name.isEmpty() && !a.equals(address) && a.startsWith(prefix)) return other;
        }
        return null;
    }

    private void renderList() {
        list.removeAllViews();
        List<Found> heardNamed = new ArrayList<>();
        List<Found> heardUnnamed = new ArrayList<>();
        List<Found> notHeard = new ArrayList<>();
        for (Found f : found.values()) {
            if (!f.seen) notHeard.add(f);
            else if (f.name.isEmpty() && f.kind == DeviceKind.OTHER) heardUnnamed.add(f);
            else heardNamed.add(f);
        }
        java.util.Comparator<Found> closestFirst = (a, b) -> {
            int ka = a.kind == DeviceKind.OTHER ? 1 : 0;
            int kb = b.kind == DeviceKind.OTHER ? 1 : 0;
            if (ka != kb) return ka - kb;
            return Integer.compare(b.rssi, a.rssi);
        };
        Collections.sort(heardNamed, closestFirst);
        Collections.sort(heardUnnamed, closestFirst);
        for (Found f : heardNamed) list.addView(row(f), Ui.matchWrap(this, 8));
        int shown = 0;
        for (Found f : heardUnnamed) {
            if (shown++ >= MAX_UNNAMED_ROWS) break;
            list.addView(row(f), Ui.matchWrap(this, 8));
        }
        if (heardUnnamed.size() > MAX_UNNAMED_ROWS) {
            list.addView(Ui.text(this, (heardUnnamed.size() - MAX_UNNAMED_ROWS)
                    + " autre(s) appareil(s) sans nom, plus lointain(s), non affiché(s).", 12, Ui.MUTED),
                    Ui.matchWrap(this, 8));
        }
        if (!notHeard.isEmpty()) {
            list.addView(Ui.text(this, "Associés au téléphone, mais pas entendus pendant cette recherche :", 12, Ui.MUTED),
                    Ui.matchWrap(this, 14));
            for (Found f : notHeard) list.addView(row(f), Ui.matchWrap(this, 6));
        }
    }

    private View row(Found f) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        boolean likely = f.seen && f.kind != DeviceKind.OTHER;
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                Ui.outlined(this, f.seen ? Ui.SURFACE2 : Ui.SURFACE, likely ? Ui.ACCENT : Ui.BORDER, 14), null));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        String icon = f.kind == DeviceKind.WATCH ? "⌚ " : f.kind == DeviceKind.GLASSES ? "👓 " : "";
        String title = f.name.isEmpty() ? "Appareil sans nom · " + f.device.getAddress() : f.name;
        row.addView(Ui.bold(this, icon + title, 16, f.seen ? Ui.TEXT : Ui.MUTED));
        StringBuilder detail = new StringBuilder(f.kind == DeviceKind.OTHER ? "Autre appareil" : f.kind.label + " probable");
        if (!f.hint.isEmpty()) detail.append(" · ").append(f.hint);
        detail.append(" · ").append(f.seen ? signal(f.rssi) : "pas entendu");
        if (f.bonded) detail.append(" · associé au téléphone");
        row.addView(Ui.text(this, detail.toString(), 13, Ui.MUTED));
        row.setOnClickListener(v -> connect(f));
        return row;
    }

    private static String signal(int rssi) {
        if (rssi == Integer.MIN_VALUE) return "pas entendu";
        if (rssi >= -60) return "tout près";
        if (rssi >= -80) return "proche";
        return "loin";
    }

    // ------------------------------------------------------------------ connexion et lecture

    private void connect(Found f) {
        stopScan();
        current = f;
        attempt = 1;
        sheet = new DeviceSheet();
        sheet.name = f.name;
        sheet.address = f.device.getAddress();
        sheet.kind = f.kind;
        sheetCard.setVisibility(View.GONE);
        Log.i(TAG, "connexion à " + label(f.name, sheet.address) + (f.seen ? "" : " (pas entendu pendant la recherche)"));
        openLink();
    }

    /** Ouvre la liaison vers {@link #current}. Appelé pour le premier essai, puis pour le second. */
    private void openLink() {
        closeGatt();
        final int mine = ++session;
        final Found f = current;
        sheet.services.clear();
        toRead.clear();
        setStatus((attempt == 1 ? "Connexion à " : "Second essai de connexion à ") + label(f.name, sheet.address) + "…",
                Ui.ACCENT);
        try {
            gatt = f.device.connectGatt(this, false, new Reader(mine), BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException e) {
            setStatus("Autorisation Bluetooth refusée.", Ui.DANGER);
            return;
        }
        handler.postDelayed(() -> {
            if (mine != session || finishedSession == mine) return;
            Log.w(TAG, "délai dépassé");
            if (sheet.services.isEmpty()) linkFailed("pas de réponse");
            else finishRead("Lecture incomplète : l'appareil a cessé de répondre.");
        }, SESSION_TIMEOUT_MS);
    }

    /** La liaison n'a pas tenu avant toute lecture : second essai si l'appareil a été entendu, explication sinon. */
    private void linkFailed(String what) {
        session++;
        closeGatt();
        final Found f = current;
        if (f != null && f.seen && attempt == 1) {
            attempt = 2;
            Log.i(TAG, "second essai après : " + what);
            setStatus("Premier essai sans succès (" + what + "). Nouvel essai…", Ui.ACCENT);
            final int wait = session;
            handler.postDelayed(() -> {
                if (wait == session && current == f) openLink();
            }, 700);
            return;
        }
        Log.w(TAG, "connexion abandonnée : " + what + (f != null && !f.seen ? " (appareil non entendu)" : ""));
        if (f != null && !f.seen) setStatus("Pas de liaison (" + what + "). " + NOT_SEEN_HINT, Ui.WARN);
        else setStatus("Pas de liaison (" + what + "). " + ONE_APP_HINT, Ui.WARN);
    }

    /** Reçoit les réponses Bluetooth d'une connexion et les ramène sur le fil de l'écran. */
    private final class Reader extends BluetoothGattCallback {
        private final int mine;

        Reader(int mine) { this.mine = mine; }

        @Override public void onConnectionStateChange(BluetoothGatt g, int code, int newState) {
            handler.post(() -> {
                if (mine != session) {
                    closeQuietly(g);
                    return;
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    Log.i(TAG, "connecté (code " + code + ")");
                    setStatus("Connecté. Lecture des services…", Ui.ACCENT);
                    boolean started;
                    try {
                        started = g.discoverServices();
                    } catch (SecurityException e) {
                        started = false;
                    }
                    if (!started) finishRead("L'appareil n'a pas donné ses services.");
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Log.i(TAG, "déconnecté (code " + code + ")");
                    if (finishedSession == mine) closeGatt();
                    else if (sheet.services.isEmpty()) linkFailed("code " + code);
                    else finishRead("Lecture incomplète : la liaison a été coupée (code " + code + ").");
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int code) {
            handler.post(() -> {
                if (mine == session) collect(g, code);
            });
        }

        /** Android 12 et avant. */
        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int code) {
            byte[] value = c.getValue();
            deliver(g, c.getUuid(), value == null ? null : value.clone(), code);
        }

        /** Android 13 et après : la valeur arrive avec l'appel. */
        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int code) {
            deliver(g, c.getUuid(), value == null ? null : value.clone(), code);
        }

        private void deliver(BluetoothGatt g, UUID uuid, byte[] value, int code) {
            handler.post(() -> {
                if (mine != session || finishedSession == mine) return;
                store(uuid, value, code);
                readNext(g);
            });
        }
    }

    private void collect(BluetoothGatt g, int code) {
        if (code != BluetoothGatt.GATT_SUCCESS) {
            finishRead("Services illisibles (code " + code + ").");
            return;
        }
        for (BluetoothGattService service : g.getServices()) {
            String serviceLabel = DeviceRecognizer.label(service.getUuid());
            sheet.services.add(serviceLabel);
            StringBuilder line = new StringBuilder("service ").append(serviceLabel).append(" :");
            for (BluetoothGattCharacteristic c : service.getCharacteristics()) {
                int props = c.getProperties();
                line.append(' ').append(DeviceRecognizer.label(c.getUuid())).append('[').append(properties(props)).append(']');
                if (wanted(c.getUuid()) && (props & BluetoothGattCharacteristic.PROPERTY_READ) != 0) toRead.add(c);
            }
            Log.i(TAG, line.toString());
        }
        if (sheet.kind == DeviceKind.OTHER && (sheet.speaksMoyoung() || sheet.speaksGloryFitPro())) sheet.kind = DeviceKind.WATCH;
        if (sheet.kind == DeviceKind.OTHER && sheet.speaksHeyCyan()) sheet.kind = DeviceKind.GLASSES;
        setStatus("Lecture du fabricant et de la batterie…", Ui.ACCENT);
        readNext(g);
    }

    private static boolean wanted(UUID uuid) {
        return MANUFACTURER.equals(uuid) || MODEL.equals(uuid) || FIRMWARE.equals(uuid) || HARDWARE.equals(uuid)
                || SOFTWARE.equals(uuid) || BATTERY.equals(uuid);
    }

    private void readNext(BluetoothGatt g) {
        while (true) {
            BluetoothGattCharacteristic next = toRead.poll();
            if (next == null) {
                finishRead(null);
                return;
            }
            boolean asked;
            try {
                asked = g.readCharacteristic(next);
            } catch (SecurityException e) {
                asked = false;
            }
            if (asked) return;
            Log.w(TAG, "lecture refusée : " + DeviceRecognizer.label(next.getUuid()));
        }
    }

    private void store(UUID uuid, byte[] value, int code) {
        String what = DeviceRecognizer.label(uuid);
        if (code != BluetoothGatt.GATT_SUCCESS || value == null) {
            Log.w(TAG, "lecture en échec : " + what + " (code " + code + ")");
            return;
        }
        if (BATTERY.equals(uuid)) {
            if (value.length > 0) sheet.battery = value[0] & 0xFF;
        } else {
            String text = new String(value, StandardCharsets.UTF_8).replace('\u0000', ' ').trim();
            if (MANUFACTURER.equals(uuid)) sheet.manufacturer = text;
            else if (MODEL.equals(uuid)) sheet.model = text;
            else if (HARDWARE.equals(uuid) && sheet.model.isEmpty()) sheet.model = text;
            else if (FIRMWARE.equals(uuid)) sheet.firmware = text;
            else if (SOFTWARE.equals(uuid) && sheet.firmware.isEmpty()) sheet.firmware = text;
        }
        Log.i(TAG, "lu : " + what);
    }

    /** Affiche la fiche et coupe la liaison. {@code problem} est null quand tout a été lu. */
    private void finishRead(String problem) {
        finishedSession = session;
        if (sheet.kind == DeviceKind.OTHER && (sheet.speaksMoyoung() || sheet.speaksGloryFitPro())) sheet.kind = DeviceKind.WATCH;
        if (sheet.kind == DeviceKind.OTHER && sheet.speaksHeyCyan()) sheet.kind = DeviceKind.GLASSES;
        Log.i(TAG, "fiche : " + sheet.summary().replace("\n", " | "));
        sheetText.setText(sheet.summary() + "\n\nA21 l'a seulement lu : rien ne lui a été envoyé et il n'est pas encore relié. "
                + "Pour qu'A21 le retienne, touche le bouton qui lui correspond.");
        sheetCard.setVisibility(View.VISIBLE);
        setStatus(problem == null ? "Lecture terminée. Choisis ci-dessous : « C'est ma montre » ou « Ce sont mes lunettes »."
                : problem, problem == null ? Ui.OK : Ui.WARN);
        closeGatt();
    }

    private void closeGatt() {
        BluetoothGatt g = gatt;
        gatt = null;
        closeQuietly(g);
    }

    private static void closeQuietly(BluetoothGatt g) {
        if (g == null) return;
        try {
            g.disconnect();
            g.close();
        } catch (SecurityException ignored) {
            // Autorisation retirée entre-temps : la liaison est déjà coupée par Android.
        }
    }

    // ------------------------------------------------------------------ petits outils

    private void setStatus(String text, int color) {
        status.setText(text);
        status.setTextColor(color);
    }

    private static String label(String name, String address) {
        return name == null || name.isEmpty() ? address : name + " (" + address + ")";
    }

    private static String safeName(BluetoothDevice device) {
        try {
            return device.getName();
        } catch (SecurityException e) {
            return null;
        }
    }

    private static int[] services16(ScanRecord record) {
        List<ParcelUuid> uuids = record == null ? null : record.getServiceUuids();
        if (uuids == null) return new int[0];
        int[] out = new int[uuids.size()];
        int n = 0;
        for (ParcelUuid u : uuids) {
            int s = DeviceRecognizer.short16(u.getUuid().getMostSignificantBits(), u.getUuid().getLeastSignificantBits());
            if (s >= 0) out[n++] = s;
        }
        return Arrays.copyOf(out, n);
    }

    /** Ce qu'un appareil annonce : services, fabricant, données de service. Pour le journal seulement. */
    private static String describe(ScanRecord record) {
        if (record == null) return "annonce vide";
        StringBuilder sb = new StringBuilder("services [");
        List<ParcelUuid> uuids = record.getServiceUuids();
        if (uuids != null) {
            for (int i = 0; i < uuids.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(DeviceRecognizer.label(uuids.get(i).getUuid()));
            }
        }
        sb.append(']');
        SparseArray<byte[]> maker = record.getManufacturerSpecificData();
        if (maker != null) {
            for (int i = 0; i < maker.size(); i++) {
                sb.append(String.format(java.util.Locale.ROOT, " · fabricant 0x%04X : ", maker.keyAt(i)))
                        .append(MoyoungFrame.hex(head(maker.valueAt(i))));
            }
        }
        Map<ParcelUuid, byte[]> data = record.getServiceData();
        if (data != null) {
            for (Map.Entry<ParcelUuid, byte[]> e : data.entrySet()) {
                sb.append(" · données ").append(DeviceRecognizer.label(e.getKey().getUuid())).append(" : ")
                        .append(MoyoungFrame.hex(head(e.getValue())));
            }
        }
        return sb.toString();
    }

    /** Les seize premiers octets, pour ne pas noyer le journal. */
    private static byte[] head(byte[] bytes) {
        if (bytes == null) return new byte[0];
        return bytes.length <= 16 ? bytes : Arrays.copyOf(bytes, 16);
    }

    /** L = lecture, E = écriture, e = écriture sans réponse, N = notification, I = indication. */
    private static String properties(int props) {
        StringBuilder sb = new StringBuilder();
        if ((props & BluetoothGattCharacteristic.PROPERTY_READ) != 0) sb.append('L');
        if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) sb.append('E');
        if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) sb.append('e');
        if ((props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) sb.append('N');
        if ((props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) sb.append('I');
        return sb.toString();
    }

    private static UUID uuid16(int value) {
        return UUID.fromString(String.format(java.util.Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", value));
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
