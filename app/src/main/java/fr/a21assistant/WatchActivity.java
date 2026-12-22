package fr.a21assistant;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

import fr.a21assistant.devices.GloryFitProFrame;
import fr.a21assistant.devices.MoyoungFrame;

/**
 * Montre : A21 se relie à la montre et ÉCOUTE ce qu'elle annonce (protocole GloryFit Pro :
 * service 0x55FF / notification 0x35F2, service 0x56FF / notification 0x34F2).
 *
 * Cette version n'envoie aucune commande à la montre : elle demande seulement à recevoir
 * ses annonces, et les traduit trame par trame. Le journal Android porte l'étiquette « A21Montre ».
 */
@SuppressLint("MissingPermission")
public class WatchActivity extends Activity {
    private static final String TAG = "A21Montre";
    private static final int PERMISSION_REQUEST = 23;
    private static final int JOURNAL_MAX = 60;
    private static final int WANTED_MTU = 247;
    private static final long LINK_TIMEOUT_MS = 20_000;

    private static final UUID COMMAND_SERVICE = uuid16(0x55FF);
    private static final UUID COMMAND_NOTIFY = uuid16(0x35F2);
    private static final UUID DATA_SERVICE = uuid16(0x56FF);
    private static final UUID DATA_NOTIFY = uuid16(0x34F2);
    private static final UUID CLIENT_CONFIG = uuid16(0x2902);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> journal = new ArrayDeque<>();
    private final ArrayDeque<BluetoothGattCharacteristic> toSubscribe = new ArrayDeque<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE);

    private String address = "";
    private String name = "";
    private String protocol = "";
    private BluetoothGatt gatt;
    private int session;
    private boolean working;
    private boolean listening;
    private int subscribed;

    private TextView mine;
    private TextView state;
    private TextView journalView;
    private Button listenButton;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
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
        TextView title = Ui.bold(this, "Montre", 24, Ui.TEXT);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        page.addView(header);

        LinearLayout watchCard = Ui.card(this);
        watchCard.addView(Ui.bold(this, "Ma montre", 18, Ui.TEXT));
        mine = Ui.text(this, "", 14, Ui.MUTED);
        mine.setPadding(0, dp(6), 0, 0);
        watchCard.addView(mine);
        Button choose = Ui.button(this, "Choisir une autre montre", false);
        choose.setOnClickListener(v -> startActivity(new Intent(this, DevicesActivity.class)));
        watchCard.addView(choose, Ui.matchWrap(this, 10));
        page.addView(watchCard, Ui.matchWrap(this, 18));

        LinearLayout listenCard = Ui.card(this);
        listenCard.addView(Ui.bold(this, "Écouter la montre", 18, Ui.TEXT));
        state = Ui.text(this, "", 14, Ui.MUTED);
        state.setPadding(0, dp(6), 0, 0);
        listenCard.addView(state);
        listenButton = Ui.button(this, "Écouter la montre", true);
        listenButton.setOnClickListener(v -> toggle());
        listenCard.addView(listenButton, Ui.matchWrap(this, 12));
        TextView note = Ui.text(this, "A21 se relie à la montre et note tout ce qu'elle annonce. Pendant l'écoute, "
                + "utilise la montre : cherche le téléphone, change un réglage, lance la musique. "
                + "A21 ne lui envoie aucune commande.", 12, Ui.MUTED);
        note.setPadding(0, dp(12), 0, 0);
        listenCard.addView(note);
        page.addView(listenCard, Ui.matchWrap(this, 14));

        LinearLayout journalCard = Ui.card(this);
        journalCard.addView(Ui.bold(this, "Ce que dit la montre", 18, Ui.TEXT));
        journalView = Ui.text(this, "Rien pour l'instant.", 12, Ui.MUTED);
        journalView.setTypeface(Typeface.MONOSPACE);
        journalView.setPadding(0, dp(6), 0, 0);
        journalView.setTextIsSelectable(true);
        journalCard.addView(journalView);
        page.addView(journalCard, Ui.matchWrap(this, 14));

        LinearLayout missing = Ui.card(this);
        missing.addView(Ui.bold(this, "Ce qui manque encore", 18, Ui.TEXT));
        TextView why = Ui.text(this, "Pour régler la montre et lui envoyer des notifications, A21 doit connaître le numéro "
                + "de chacune de ses commandes. Le format de ses trames est connu ; la liste des commandes ne l'est pas encore.",
                14, Ui.MUTED);
        why.setPadding(0, dp(6), 0, 0);
        missing.addView(why);
        page.addView(missing, Ui.matchWrap(this, 14));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        SharedPreferences p = getSharedPreferences(DevicesActivity.PREFS, MODE_PRIVATE);
        address = p.getString("watch_address", "");
        name = p.getString("watch_name", "");
        protocol = p.getString("watch_protocol", "");
        render();
    }

    @Override protected void onDestroy() {
        stop(null);
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ------------------------------------------------------------------ écoute

    private void toggle() {
        if (working || listening) {
            stop("Écoute arrêtée.");
            return;
        }
        if (address.isEmpty()) return;
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN},
                    PERMISSION_REQUEST);
            return;
        }
        start();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != PERMISSION_REQUEST) return;
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) start();
        else setState("Sans l'autorisation « Appareils à proximité », A21 ne peut pas écouter la montre.", Ui.WARN);
    }

    private void start() {
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            setState("Le Bluetooth est éteint. Allume-le, puis recommence.", Ui.WARN);
            return;
        }
        final int mine = ++session;
        working = true;
        listening = false;
        subscribed = 0;
        toSubscribe.clear();
        note("connexion à la montre…");
        setState("Connexion à la montre…", Ui.ACCENT);
        try {
            BluetoothDevice device = adapter.getRemoteDevice(address);
            gatt = device.connectGatt(this, false, new Listener(mine), BluetoothDevice.TRANSPORT_LE);
        } catch (IllegalArgumentException | SecurityException e) {
            stop("Connexion impossible : " + e.getMessage());
            return;
        }
        render();
        handler.postDelayed(() -> {
            if (mine == session && working && !listening) stop("Pas de réponse de la montre. Allume-la et pose-la près du téléphone.");
        }, LINK_TIMEOUT_MS);
    }

    /** Coupe la liaison. {@code message} est affiché s'il n'est pas null. */
    private void stop(String message) {
        session++;
        working = false;
        listening = false;
        BluetoothGatt g = gatt;
        gatt = null;
        if (g != null) {
            try {
                g.disconnect();
                g.close();
            } catch (SecurityException ignored) {
                // Autorisation retirée entre-temps : Android a déjà coupé la liaison.
            }
        }
        if (message != null) {
            note(message);
            setState(message, Ui.MUTED);
        }
        if (listenButton != null) render();
    }

    private final class Listener extends BluetoothGattCallback {
        private final int mine;

        Listener(int mine) { this.mine = mine; }

        @Override public void onConnectionStateChange(BluetoothGatt g, int code, int newState) {
            handler.post(() -> {
                if (mine != session) return;
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    note("reliée (code " + code + ")");
                    boolean asked;
                    try {
                        asked = g.requestMtu(WANTED_MTU);
                    } catch (SecurityException e) {
                        asked = false;
                    }
                    if (!asked) discover(g);
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    stop("Liaison fermée par la montre (code " + code + ").");
                }
            });
        }

        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int code) {
            handler.post(() -> {
                if (mine != session) return;
                note("taille de paquet : " + mtu + " octets");
                discover(g);
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int code) {
            handler.post(() -> {
                if (mine != session) return;
                if (code != BluetoothGatt.GATT_SUCCESS) {
                    stop("Services illisibles (code " + code + ").");
                    return;
                }
                queue(g, COMMAND_SERVICE, COMMAND_NOTIFY);
                queue(g, DATA_SERVICE, DATA_NOTIFY);
                if (toSubscribe.isEmpty()) {
                    stop("Cette montre n'a pas les services GloryFit Pro : A21 ne sait pas encore l'écouter.");
                    return;
                }
                subscribeNext(g);
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int code) {
            handler.post(() -> {
                if (mine != session) return;
                if (code == BluetoothGatt.GATT_SUCCESS) subscribed++;
                else note("abonnement refusé (code " + code + ")");
                subscribeNext(g);
            });
        }

        /** Android 12 et avant. */
        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] value = c.getValue();
            deliver(c.getUuid(), value == null ? null : value.clone());
        }

        /** Android 13 et après : la valeur arrive avec l'appel. */
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            deliver(c.getUuid(), value == null ? null : value.clone());
        }

        private void deliver(UUID uuid, byte[] value) {
            handler.post(() -> {
                if (mine == session) heard(uuid, value);
            });
        }
    }

    private void discover(BluetoothGatt g) {
        boolean started;
        try {
            started = g.discoverServices();
        } catch (SecurityException e) {
            started = false;
        }
        if (!started) stop("La montre n'a pas donné ses services.");
    }

    private void queue(BluetoothGatt g, UUID service, UUID characteristic) {
        BluetoothGattService s = g.getService(service);
        BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(characteristic);
        if (c != null) toSubscribe.add(c);
    }

    /** Demande à recevoir les annonces de la montre : c'est la seule chose qu'A21 lui écrit. */
    @SuppressWarnings("deprecation")
    private void subscribeNext(BluetoothGatt g) {
        while (true) {
            BluetoothGattCharacteristic c = toSubscribe.poll();
            if (c == null) {
                if (subscribed == 0) {
                    stop("La montre a refusé l'écoute.");
                    return;
                }
                working = false;
                listening = true;
                note("à l'écoute (" + subscribed + " canal ou canaux)");
                setState("À l'écoute. Utilise la montre : tout ce qu'elle annonce s'affiche ci-dessous.", Ui.OK);
                render();
                return;
            }
            try {
                BluetoothGattDescriptor d = c.getDescriptor(CLIENT_CONFIG);
                if (d != null && g.setCharacteristicNotification(c, true)) {
                    d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    if (g.writeDescriptor(d)) return;
                }
            } catch (SecurityException ignored) {
                // On passe au canal suivant.
            }
            note("canal indisponible");
        }
    }

    private void heard(UUID uuid, byte[] value) {
        String channel = COMMAND_NOTIFY.equals(uuid) ? "commandes" : DATA_NOTIFY.equals(uuid) ? "données" : "autre";
        String hex = MoyoungFrame.hex(value);
        GloryFitProFrame frame = GloryFitProFrame.parse(value);
        Log.i(TAG, "annonce (" + channel + ") : " + hex);
        note(channel + " : " + (frame == null ? hex : frame.describe()));
        render();
    }

    // ------------------------------------------------------------------ écran

    private void render() {
        boolean chosen = !address.isEmpty();
        mine.setText(!chosen ? "Aucune montre choisie. Passe par « Choisir une autre montre », touche ta montre, "
                + "puis « C'est ma montre »."
                : (name.isEmpty() ? address : name + " (" + address + ")") + "\nProtocole : "
                        + (protocol.isEmpty() ? "inconnu" : protocol));
        listenButton.setEnabled(chosen);
        listenButton.setAlpha(chosen ? 1f : 0.45f);
        listenButton.setText(working ? "Annuler" : listening ? "Arrêter l'écoute" : "Écouter la montre");
        if (!working && !listening && state.getText().length() == 0) {
            setState("A21 n'écoute pas la montre pour l'instant.", Ui.MUTED);
        }
        if (!journal.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String line : journal) sb.append(line).append('\n');
            journalView.setText(sb.toString().trim());
        }
    }

    private void setState(String text, int color) {
        state.setText(text);
        state.setTextColor(color);
    }

    private void note(String line) {
        Log.i(TAG, line);
        journal.addFirst(clock.format(new Date()) + "  " + line);
        while (journal.size() > JOURNAL_MAX) journal.removeLast();
    }

    private static UUID uuid16(int value) {
        return UUID.fromString(String.format(Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", value));
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
