package fr.a21assistant;

import android.app.Application;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.oudmon.ble.base.bluetooth.BleAction;
import com.oudmon.ble.base.bluetooth.BleBaseControl;
import com.oudmon.ble.base.bluetooth.BleOperateManager;
import com.oudmon.ble.base.bluetooth.DeviceManager;
import com.oudmon.ble.base.bluetooth.LargeDataParser;
import com.oudmon.ble.base.bluetooth.QCBluetoothCallbackCloneReceiver;
import com.oudmon.ble.base.communication.LargeDataHandler;
import com.oudmon.ble.base.communication.bigData.resp.GlassModelControlResponse;
import com.oudmon.ble.base.communication.bigData.resp.GlassesDeviceNotifyListener;
import com.oudmon.ble.base.communication.bigData.resp.GlassesDeviceNotifyRsp;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

import fr.a21assistant.devices.HeyCyanFrame;
import fr.a21assistant.devices.MoyoungFrame;
import fr.a21assistant.devices.VendorFault;

/**
 * Liaison avec les lunettes HeyCyan, par le SDK de leur fabricant (glasses_sdk_20250723_v01.aar).
 * Un seul exemplaire pour toute l'appli : la liaison survit quand on quitte l'écran Lunettes.
 *
 * Les commandes suivent l'exemple officiel du SDK :
 *   photo            02 01 01
 *   vidéo            02 01 02 (démarrer) · 02 01 03 (arrêter)
 *   audio            02 01 08 (démarrer) · 02 01 0c (arrêter)
 *   médias en attente 02 04
 *
 * Tout l'état est lu et modifié sur le fil de l'écran ; le SDK répond sur ses propres fils,
 * chaque réponse est donc ramenée sur le fil de l'écran avant d'être traitée.
 * Le journal Android porte l'étiquette « A21Lunettes ».
 *
 * Le volume n'est pas demandé : les M02S (logiciel A02S_1.00.37) répondent par une trame de
 * 7 octets que le SDK lit jusqu'à l'octet 19, ce qui arrêtait l'appli (22/12). Chaque trame
 * reçue est notée telle quelle dans le journal Android, et une erreur interne du SDK est
 * retenue par VendorGuard au lieu de fermer l'appli.
 */
final class GlassesLink {
    interface Listener {
        void onGlassesChanged();
    }

    static final String TAG = "A21Lunettes";
    private static final int JOURNAL_MAX = 60;
    private static final long CONNECT_TIMEOUT_MS = 25_000;
    /** Délais avant un nouvel essai de connexion, de plus en plus longs. */
    private static final long[] RETRY_MS = {5_000, 20_000, 60_000, 120_000};
    /** Au-delà, la liaison est coupée : le SDK ne comprend visiblement pas ces lunettes. */
    private static final int VENDOR_FAULTS_MAX = 8;
    static final String GUARD_TRIAL_FLAG = "essai_garde";

    private static GlassesLink instance;

    static synchronized GlassesLink get(Context context) {
        if (instance == null) instance = new GlassesLink(context.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> journal = new ArrayDeque<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE);
    private Listener listener;
    private Listener watcher;
    private boolean sdkReady;
    private int attempt;
    private int vendorFaults;
    /** Les lunettes sont voulues reliées : A21 se relie de lui-même quand la liaison tombe. */
    private boolean wanted;
    private String wantedAddress = "";
    private int retries;
    private boolean guardTrial;
    /** La dernière trame reçue des lunettes, telle quelle. */
    private String lastFrame = "";
    private byte[] lastFrameBytes;

    boolean connecting;
    boolean linked;
    /** A21 attend de pouvoir se relier aux lunettes de lui-même. */
    boolean waiting;
    /** Pourcentage de batterie, -1 tant qu'il n'est pas connu. */
    int battery = -1;
    boolean charging;
    String firmware = "";
    String hardware = "";
    String wifiFirmware = "";
    /** Médias encore dans les lunettes, -1 tant que ce n'est pas connu. */
    int photos = -1;
    int videos = -1;
    int audios = -1;
    boolean videoOn;
    boolean audioOn;

    private GlassesLink(Context app) {
        this.app = app;
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Un second écouteur, pour le service de liaison : les écrans gardent le premier. */
    void setWatcher(Listener watcher) {
        this.watcher = watcher;
    }

    // ------------------------------------------------------------------ SDK

    private boolean init() {
        if (sdkReady) return true;
        try {
            Application application = (Application) app;
            VendorGuard.install(error -> main.post(() -> onVendorFault(error)));
            // Enregistré avant les récepteurs du SDK : la trame est notée même si le SDK échoue à la lire.
            LocalBroadcastManager.getInstance(app).registerReceiver(frames, new IntentFilter(BleAction.BLE_CHARACTERISTIC_CHANGED));
            LargeDataHandler.getInstance();
            BleOperateManager.getInstance(application);
            BleOperateManager.getInstance().setApplication(application);
            BleOperateManager.getInstance().init();
            LocalBroadcastManager.getInstance(app).registerReceiver(receiver, BleAction.getIntentFilter());
            BleBaseControl.getInstance(app).setmContext(app);
            sdkReady = true;
            note("SDK des lunettes prêt");
            File trial = new File(app.getFilesDir(), GUARD_TRIAL_FLAG);
            if (trial.exists() && trial.delete()) main.post(this::tryGuard);
            return true;
        } catch (Throwable t) {
            fail("démarrage du SDK", t);
            return false;
        }
    }

    /** Note chaque trame reçue des lunettes, sans rien en faire d'autre. */
    private final BroadcastReceiver frames = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            try {
                byte[] value = intent.getByteArrayExtra(BleAction.EXTRA_VALUE);
                String uuid = intent.getStringExtra(BleAction.EXTRA_CHARACTER_UUID);
                lastFrameBytes = value == null ? null : value.clone();
                lastFrame = MoyoungFrame.hex(value);
                Log.i(TAG, "trame " + (uuid == null || uuid.length() < 8 ? "?" : uuid.substring(4, 8)) + " : " + lastFrame);
            } catch (Throwable t) {
                Log.w(TAG, "trame illisible", t);
            }
        }
    };

    /**
     * Essai de la garde, à la demande (fichier « essai_garde » dans le dossier privé de l'appli,
     * effacé dès qu'il est lu) : on donne au SDK la trame courte du 22/12, celle qui arrêtait
     * l'appli. Rien n'est envoyé aux lunettes.
     */
    private void tryGuard() {
        guardTrial = true;
        note("essai de la garde : trame courte donnée au SDK");
        changed();
        LargeDataParser.getInstance().parseBigLargeData(LargeDataParser.uuid_notify,
                new byte[]{(byte) 0xBC, 0x51, 0x00, 0x00, 0x00, 0x00, 0x00});
        guardTrial = false;
        note("essai de la garde : le SDK a lu la trame sans erreur, rien à retenir");
        changed();
    }

    /** Une erreur née dans le SDK, retenue par VendorGuard. */
    private void onVendorFault(Throwable error) {
        if (guardTrial) {
            guardTrial = false;
            note("essai de la garde réussi : erreur du SDK retenue (" + VendorFault.describe(error) + "), l'appli reste ouverte");
            changed();
            return;
        }
        vendorFaults++;
        note("réponse des lunettes que le SDK n'a pas su lire (" + VendorFault.describe(error) + ")"
                + (lastFrame.isEmpty() ? "" : " · trame " + lastFrame));
        if (vendorFaults == VENDOR_FAULTS_MAX && (linked || connecting)) {
            note("trop de réponses illisibles : A21 coupe la liaison");
            disconnect();
            return;
        }
        changed();
    }

    private final QCBluetoothCallbackCloneReceiver receiver = new QCBluetoothCallbackCloneReceiver() {
        @Override public void connectStatue(BluetoothDevice device, boolean connected) {
            main.post(() -> {
                note(connected ? "liaison Bluetooth ouverte" : "liaison Bluetooth fermée");
                if (!connected) {
                    boolean was = linked || connecting;
                    linked = false;
                    connecting = false;
                    videoOn = false;
                    audioOn = false;
                    if (was) retryLater();
                }
                changed();
            });
        }

        @Override public void onServiceDiscovered() {
            main.post(() -> {
                try {
                    // À faire avant toute commande, d'après l'exemple officiel.
                    LargeDataHandler.getInstance().initEnable();
                    BleOperateManager.getInstance().setReady(true);
                    LargeDataHandler.getInstance().addOutDeviceListener(100, reports);
                } catch (Throwable t) {
                    fail("préparation de la liaison", t);
                    return;
                }
                linked = true;
                connecting = false;
                waiting = false;
                retries = 0;
                note("lunettes reliées");
                changed();
                main.postDelayed(GlassesLink.this::refresh, 600);
            });
        }
    };

    /** Ce que les lunettes annoncent d'elles-mêmes : batterie, bouton, micro. */
    private final GlassesDeviceNotifyListener reports = new GlassesDeviceNotifyListener() {
        @Override public void parseData(int cmdType, GlassesDeviceNotifyRsp response) {
            final byte[] data = response == null ? null : response.getLoadData();
            main.post(() -> onReport(data));
        }
    };

    private void onReport(byte[] data) {
        Log.i(TAG, "rapport : " + MoyoungFrame.hex(data));
        if (data == null || data.length < 8) {
            note("rapport court : " + MoyoungFrame.hex(data));
            changed();
            return;
        }
        int kind = data[6] & 0xFF;
        int value = data[7] & 0xFF;
        switch (kind) {
            case 0x05:
                battery = value;
                charging = data.length > 8 && data[8] == 1;
                note("batterie " + battery + " %" + (charging ? ", en charge" : ""));
                break;
            case 0x02:
                note("bouton des lunettes : photo pour l'assistant");
                break;
            case 0x03:
                note(value == 1 ? "micro des lunettes ouvert" : "micro des lunettes fermé");
                break;
            case 0x04:
                note("mise à jour des lunettes en cours");
                break;
            case 0x0C:
                note("pause demandée depuis les lunettes");
                break;
            case 0x0D:
                note("les lunettes demandent à être dissociées de l'appli");
                break;
            default:
                note(String.format(Locale.ROOT, "rapport 0x%02X, valeur %d", kind, value));
        }
        changed();
    }

    // ------------------------------------------------------------------ liaison

    /**
     * Relie les lunettes, et les garde reliées : si la liaison tombe ou ne se fait pas, A21
     * réessaie de lui-même, de plus en plus rarement, jusqu'à {@link #disconnect()}.
     */
    void connect(String address) {
        if (address == null || address.isEmpty() || linked || connecting) {
            changed();
            return;
        }
        wanted = true;
        wantedAddress = address;
        retries = 0;
        open();
    }

    private void open() {
        if (!init()) {
            changed();
            return;
        }
        final int mine = ++attempt;
        connecting = true;
        linked = false;
        vendorFaults = 0;
        note(retries == 0 ? "connexion aux lunettes…" : "nouvel essai de connexion aux lunettes…");
        try {
            DeviceManager.getInstance().setDeviceAddress(wantedAddress);
            BleOperateManager.getInstance().setNeedConnect(true);
            BleOperateManager.getInstance().connectDirectly(wantedAddress);
        } catch (Throwable t) {
            connecting = false;
            wanted = false;
            fail("connexion", t);
        }
        changed();
        main.postDelayed(() -> {
            if (mine != attempt || linked || !connecting) return;
            connecting = false;
            if (retries == 0) note("pas de réponse : lunettes éteintes, trop loin, ou tenues par une autre appli");
            retryLater();
            changed();
        }, CONNECT_TIMEOUT_MS);
    }

    /** Programme un nouvel essai tant que les lunettes sont voulues reliées. */
    private void retryLater() {
        if (!wanted || wantedAddress.isEmpty()) return;
        long delay = RETRY_MS[Math.min(retries, RETRY_MS.length - 1)];
        retries++;
        waiting = true;
        final int mine = attempt;
        main.postDelayed(() -> {
            if (mine == attempt && wanted && !linked && !connecting) open();
        }, delay);
    }

    void disconnect() {
        wanted = false;
        waiting = false;
        attempt++;
        if (sdkReady) {
            try {
                // Coupe la liaison et empêche la reconnexion automatique. N'efface aucune association Android.
                BleOperateManager.getInstance().unBindDevice();
            } catch (Throwable t) {
                fail("coupure", t);
            }
        }
        linked = false;
        connecting = false;
        videoOn = false;
        audioOn = false;
        note("liaison coupée par A21");
        changed();
    }

    // ------------------------------------------------------------------ état

    /** Relit batterie, versions et médias en attente, une demande après l'autre. */
    /** La batterie seule, pour la relire de loin en loin sans rien demander d'autre aux lunettes. */
    void readBattery() {
        if (!linked) return;
        run("batterie", () -> {
            LargeDataHandler.getInstance().addBatteryCallBack("a21", (cmd, r) -> main.post(() -> {
                if (r == null) return;
                battery = r.getBattery();
                charging = r.isCharging();
                note("batterie " + battery + " %" + (charging ? ", en charge" : ""));
                changed();
            }));
            LargeDataHandler.getInstance().syncBattery();
        });
    }

    void refresh() {
        if (!linked) return;
        readBattery();
        main.postDelayed(() -> run("versions", () -> LargeDataHandler.getInstance().syncDeviceInfo((cmd, r) -> main.post(() -> {
            if (r == null) return;
            firmware = text(r.getFirmwareVersion());
            hardware = text(r.getHardwareVersion());
            wifiFirmware = text(r.getWifiFirmwareVersion());
            note("versions lues");
            changed();
        }))), 500);
        main.postDelayed(() -> control("médias en attente", new byte[]{0x02, 0x04}), 1000);
    }

    String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Batterie : ").append(battery < 0 ? "pas encore lue" : battery + " %" + (charging ? " (en charge)" : ""));
        sb.append("\nLogiciel : ").append(firmware.isEmpty() ? "pas encore lu" : firmware);
        if (!hardware.isEmpty()) sb.append(" · matériel ").append(hardware);
        if (!wifiFirmware.isEmpty()) sb.append("\nLogiciel Wi-Fi : ").append(wifiFirmware);
        sb.append("\nDans les lunettes : ");
        if (photos < 0) sb.append("pas encore compté");
        else sb.append(photos).append(" photo(s), ").append(videos).append(" vidéo(s), ").append(audios).append(" audio(s)");
        return sb.toString();
    }

    String journalText() {
        if (journal.isEmpty()) return "Rien pour l'instant.";
        StringBuilder sb = new StringBuilder();
        for (String line : journal) sb.append(line).append('\n');
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ commandes

    void syncTime() {
        if (!linked) return;
        run("mise à l'heure", () -> LargeDataHandler.getInstance().syncTime((cmd, r) -> main.post(() -> {
            note("lunettes mises à l'heure");
            changed();
        })));
    }

    void takePhoto() {
        control("photo", new byte[]{0x02, 0x01, 0x01});
    }

    void video(boolean start) {
        videoOn = start;
        control(start ? "démarrage de la vidéo" : "arrêt de la vidéo", new byte[]{0x02, 0x01, (byte) (start ? 0x02 : 0x03)});
    }

    void audio(boolean start) {
        audioOn = start;
        control(start ? "démarrage de l'enregistrement audio" : "arrêt de l'enregistrement audio",
                new byte[]{0x02, 0x01, (byte) (start ? 0x08 : 0x0C)});
    }

    private void control(String what, byte[] command) {
        if (!linked) return;
        note(what + " : commande envoyée");
        changed();
        run(what, () -> LargeDataHandler.getInstance().glassesControl(command, (cmd, r) -> main.post(() -> onControl(what, r))));
    }

    private void onControl(String what, GlassModelControlResponse r) {
        if (r == null) {
            note(what + " : réponse vide");
            changed();
            return;
        }
        int type = r.getDataType();
        int code = r.getErrorCode();
        int busy = r.getWorkTypeIng();
        Log.i(TAG, what + " : type " + type + ", code " + code + ", activité " + busy + ", photos " + r.getImageCount()
                + ", vidéos " + r.getVideoCount() + ", audios " + r.getRecordCount());
        if (type == 4) {
            photos = r.getImageCount();
            videos = r.getVideoCount();
            audios = r.getRecordCount();
            note("dans les lunettes : " + photos + " photo(s), " + videos + " vidéo(s), " + audios + " audio(s)");
        } else if (type == 1 && code == 0) {
            if (busy == 2) videoOn = true;
            if (busy == 8) audioOn = true;
            note(what + " : les lunettes répondent « " + activity(busy) + " »");
        } else {
            int shortCode = HeyCyanFrame.shortReply(lastFrameBytes, HeyCyanFrame.GLASSES_CONTROL);
            if (shortCode >= 0) {
                // Les M02S répondent ainsi au compte des médias : un octet, sans le compte.
                note(what + " : les lunettes répondent par le code " + shortCode + ", sans autre donnée");
            } else {
                note(what + " : réponse non reconnue (type " + type + ", code " + code + ")"
                        + (lastFrame.isEmpty() ? "" : " · trame " + lastFrame));
            }
        }
        changed();
    }

    /** L'activité que les lunettes annoncent, d'après l'exemple officiel du SDK. */
    private static String activity(int code) {
        switch (code) {
            case 1:
            case 6: return "photo";
            case 2: return "vidéo en cours";
            case 4: return "transfert en cours";
            case 5: return "mise à jour en cours";
            case 7: return "dialogue avec l'assistant";
            case 8: return "enregistrement audio en cours";
            default: return "activité " + code;
        }
    }

    // ------------------------------------------------------------------ petits outils

    private void run(String what, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            fail(what, t);
        }
    }

    private void fail(String what, Throwable t) {
        Log.e(TAG, what + " : échec", t);
        note(what + " : échec (" + t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " : " + t.getMessage()) + ")");
        changed();
    }

    private void note(String line) {
        Log.i(TAG, line);
        journal.addFirst(clock.format(new Date()) + "  " + line);
        while (journal.size() > JOURNAL_MAX) journal.removeLast();
    }

    private void changed() {
        if (listener != null) listener.onGlassesChanged();
        if (watcher != null) watcher.onGlassesChanged();
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }
}
