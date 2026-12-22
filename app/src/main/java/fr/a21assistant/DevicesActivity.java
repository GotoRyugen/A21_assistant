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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import fr.a21assistant.devices.DeviceKind;
import fr.a21assistant.devices.DeviceRecognizer;
import fr.a21assistant.devices.DeviceSheet;

/**
 * Appareils : A21 cherche la montre et les lunettes en Bluetooth basse consommation,
 * s'y connecte lui-même (sans leur appli d'origine) et lit leur état.
 *
 * Cette version ne fait que LIRE : services, fabricant, logiciel interne, batterie.
 * Elle n'écrit rien vers les appareils. Tout est inscrit dans le journal Android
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
    private static final UUID SOFTWARE = uuid16(0x2A28);
    private static final UUID BATTERY = uuid16(0x2A19);

    /** Un appareil vu pendant la recherche, ou déjà associé au téléphone. */
    private static final class Found {
        final BluetoothDevice device;
        String name = "";
        int rssi = Integer.MIN_VALUE;
        DeviceKind kind = DeviceKind.OTHER;
        boolean bonded;

        Found(BluetoothDevice device) { this.device = device; }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Found> found = new LinkedHashMap<>();
    private final Set<String> unnamed = new HashSet<>();
    private final ArrayDeque<BluetoothGattCharacteristic> toRead = new ArrayDeque<>();

    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private boolean scanning;
    private boolean renderPending;
    private BluetoothGatt gatt;
    private DeviceSheet sheet;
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
        unnamed.clear();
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
        setStatus("Recherche des appareils proches (12 secondes)…", Ui.ACCENT);
        Log.i(TAG, "recherche lancée");
        renderList();
        handler.postDelayed(stopScanLater, SCAN_MS);
    }

    private final Runnable stopScanLater = () -> {
        if (!scanning) return;
        stopScan();
        renderList();
        setStatus(found.isEmpty() ? "Aucun appareil nommé trouvé. " + ONE_APP_HINT
                : "Recherche terminée. Touche un appareil pour qu'A21 s'y connecte et lise son état.",
                found.isEmpty() ? Ui.WARN : Ui.MUTED);
    };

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
        Log.i(TAG, "recherche arrêtée : " + found.size() + " appareil(s) nommé(s), " + unnamed.size() + " sans nom");
    }

    /** Les appareils déjà associés au téléphone : une montre déjà connue n'est pas toujours en train de s'annoncer. */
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
        int[] services = services16(record);
        DeviceKind kind = DeviceRecognizer.kind(name, services);

        Found f = found.get(address);
        if (f == null) {
            if (name.isEmpty() && kind == DeviceKind.OTHER) {
                unnamed.add(address);
                return;
            }
            f = new Found(device);
            found.put(address, f);
            Log.i(TAG, "vu : " + label(name, address) + " · " + kind.label + " · services " + Arrays.toString(hex16(services))
                    + " · signal " + result.getRssi());
        }
        if (!name.isEmpty()) f.name = name;
        if (kind != DeviceKind.OTHER) f.kind = kind;
        f.rssi = result.getRssi();
        if (!renderPending) {
            renderPending = true;
            handler.postDelayed(() -> {
                renderPending = false;
                renderList();
            }, 400);
        }
    }

    private void renderList() {
        list.removeAllViews();
        List<Found> sorted = new ArrayList<>(found.values());
        Collections.sort(sorted, (a, b) -> {
            int ka = a.kind == DeviceKind.OTHER ? 1 : 0;
            int kb = b.kind == DeviceKind.OTHER ? 1 : 0;
            if (ka != kb) return ka - kb;
            return Integer.compare(b.rssi, a.rssi);
        });
        for (Found f : sorted) list.addView(row(f), Ui.matchWrap(this, 8));
        if (!unnamed.isEmpty()) {
            TextView more = Ui.text(this, unnamed.size() + " appareil(s) sans nom non affiché(s).", 12, Ui.MUTED);
            list.addView(more, Ui.matchWrap(this, 8));
        }
    }

    private View row(Found f) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                Ui.outlined(this, Ui.SURFACE2, f.kind == DeviceKind.OTHER ? Ui.BORDER : Ui.ACCENT, 14), null));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        String icon = f.kind == DeviceKind.WATCH ? "⌚ " : f.kind == DeviceKind.GLASSES ? "👓 " : "";
        row.addView(Ui.bold(this, icon + (f.name.isEmpty() ? f.device.getAddress() : f.name), 16, Ui.TEXT));
        String detail = (f.kind == DeviceKind.OTHER ? "Autre appareil" : f.kind.label + " probable")
                + " · " + signal(f.rssi) + (f.bonded ? " · déjà associé au téléphone" : "");
        row.addView(Ui.text(this, detail, 13, Ui.MUTED));
        row.setOnClickListener(v -> connect(f));
        return row;
    }

    private static String signal(int rssi) {
        if (rssi == Integer.MIN_VALUE) return "pas vu pendant la recherche";
        if (rssi >= -60) return "tout près";
        if (rssi >= -80) return "proche";
        return "loin";
    }

    // ------------------------------------------------------------------ connexion et lecture

    private void connect(Found f) {
        stopScan();
        closeGatt();
        final int mine = ++session;
        sheet = new DeviceSheet();
        sheet.name = f.name;
        sheet.address = f.device.getAddress();
        sheet.kind = f.kind;
        toRead.clear();
        sheetCard.setVisibility(View.GONE);
        setStatus("Connexion à " + label(f.name, sheet.address) + "…", Ui.ACCENT);
        Log.i(TAG, "connexion à " + label(f.name, sheet.address));
        try {
            gatt = f.device.connectGatt(this, false, new Reader(mine), BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException e) {
            setStatus("Autorisation Bluetooth refusée.", Ui.DANGER);
            return;
        }
        handler.postDelayed(() -> {
            if (mine != session || finishedSession == mine) return;
            Log.w(TAG, "délai dépassé");
            if (sheet.services.isEmpty()) {
                setStatus("Pas de réponse de l'appareil. " + ONE_APP_HINT, Ui.WARN);
                session++;
                closeGatt();
            } else {
                finishRead("Lecture incomplète : l'appareil a cessé de répondre.");
            }
        }, SESSION_TIMEOUT_MS);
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
                    if (finishedSession != mine) {
                        setStatus("Connexion impossible ou perdue (code " + code + "). " + ONE_APP_HINT, Ui.WARN);
                        session++;
                    }
                    closeGatt();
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
        if (sheet.kind == DeviceKind.OTHER && sheet.speaksMoyoung()) sheet.kind = DeviceKind.WATCH;
        setStatus("Lecture du fabricant et de la batterie…", Ui.ACCENT);
        readNext(g);
    }

    private static boolean wanted(UUID uuid) {
        return MANUFACTURER.equals(uuid) || MODEL.equals(uuid) || FIRMWARE.equals(uuid)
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
            else if (FIRMWARE.equals(uuid)) sheet.firmware = text;
            else if (SOFTWARE.equals(uuid) && sheet.firmware.isEmpty()) sheet.firmware = text;
        }
        Log.i(TAG, "lu : " + what);
    }

    /** Affiche la fiche et coupe la liaison. {@code problem} est null quand tout a été lu. */
    private void finishRead(String problem) {
        finishedSession = session;
        if (sheet.kind == DeviceKind.OTHER && sheet.speaksMoyoung()) sheet.kind = DeviceKind.WATCH;
        Log.i(TAG, "fiche : " + sheet.summary().replace("\n", " | "));
        sheetText.setText(sheet.summary());
        sheetCard.setVisibility(View.VISIBLE);
        setStatus(problem == null ? "Lecture terminée. Rien n'a été envoyé à l'appareil." : problem,
                problem == null ? Ui.OK : Ui.WARN);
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

    private static String[] hex16(int[] services) {
        String[] out = new String[services.length];
        for (int i = 0; i < services.length; i++) out[i] = String.format(java.util.Locale.ROOT, "0x%04X", services[i]);
        return out;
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
