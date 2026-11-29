package fr.a21assistant.engine;

/**
 * Ce que le téléphone sait faire. L'implémentation Android lance des Intents
 * visibles ; l'implémentation de test enregistre les appels.
 */
public interface DeviceControls {
    void openSetting(String key) throws Exception;
    void startTimer(int seconds, String label) throws Exception;
    void setAlarm(int hour, int minute, String label) throws Exception;
    void openDialer(String number) throws Exception;
    void webSearch(String query) throws Exception;
}
