
package utb.fai;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;

import utb.fai.API.HumiditySensor;
import utb.fai.API.IrrigationSystem;
import utb.fai.Types.FaultType;

/**
 * MQTT klient pro mereni vlhkosti pudy a rizeni zavlahy.
 */
public class SoilMoistureMQTTClient {

    private MqttClient client;

    private HumiditySensor humiditySensor;
    private IrrigationSystem irrigationSystem;

    // Casovac pro periodicke odesilani vlhkosti a automaticke vypnuti.
    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(2);

    private ScheduledFuture<?> irrigationTimer;

    // Identifikator posledniho pozadavku na spusteni zavlahy.
    private long irrigationGeneration = 0;

    // Synchronizace operaci se zavlahou.
    private final Object irrigationLock = new Object();

    /**
     * Vytvori instanci MQTT klienta.
     *
     * @param sensor Senzor vlhkosti
     * @param irrigation Zarizeni pro zavlahu pudy
     */
    public SoilMoistureMQTTClient(
            HumiditySensor sensor,
            IrrigationSystem irrigation) {

        this.humiditySensor = sensor;
        this.irrigationSystem = irrigation;
    }

    /**
     * Spusti MQTT klienta.
     */
    public void start() {

        try {
            client = new MqttClient(
                    Config.BROKER,
                    Config.CLIENT_ID
            );

            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);

            client.setCallback(new MqttCallback() {

                @Override
                public void connectionLost(Throwable cause) {
                    System.err.println("MQTT connection lost: " + cause);
                }

                @Override
                public void messageArrived(
                        String topic,
                        MqttMessage message) {

                    String command = new String(
                            message.getPayload(),
                            StandardCharsets.UTF_8
                    ).trim();

                    handleCommand(command);
                }

                @Override
                public void deliveryComplete(
                        org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) {
                }
            });

            client.connect(options);

            client.subscribe(Config.TOPIC_IN);

            // Prvni mereni ihned po pripojeni.
            sendHumidity();

            // Dalsi mereni kazdych 10 sekund.
            scheduler.scheduleAtFixedRate(
                    this::sendHumidity,
                    10,
                    10,
                    TimeUnit.SECONDS
            );

        } catch (MqttException e) {
            System.err.println("MQTT connection error: " + e.getMessage());
        }
    }

    /**
     * Zpracovani prijateho MQTT prikazu.
     */
    private void handleCommand(String command) {

        switch (command) {

            case Config.REQUEST_GET_HUMIDITY:
                sendHumidity();
                break;

            case Config.REQUEST_GET_STATUS:
                sendIrrigationStatus();
                break;

            case Config.REQUEST_START_IRRIGATION:
                startIrrigation();
                break;

            case Config.REQUEST_STOP_IRRIGATION:
                stopIrrigation();
                break;

            default:
                // Neznamy prikaz ignorujeme.
                break;
        }
    }

    /**
     * Odesle aktualni hodnotu vlhkosti.
     */
    private void sendHumidity() {

        try {
            float humidity = humiditySensor.readRAWValue();

            if (humiditySensor.hasFault()) {
                sendFault(FaultType.HUMIDITY_SENSOR_FAULT);
                return;
            }

            // Neplatnou hodnotu neodesilame.
            if (humidity < 0 || Float.isNaN(humidity)
                    || Float.isInfinite(humidity)) {
                return;
            }

            publish(
                    Config.RESPONSE_HUMIDITY + ";" + Float.toString(humidity)
            );

        } catch (Exception e) {
            System.err.println("Humidity sensor error: " + e.getMessage());

            if (humiditySensor.hasFault()) {
                sendFault(FaultType.HUMIDITY_SENSOR_FAULT);
            }
        }
    }

    /**
     * Spusti zavlahu nebo obnovi jeji casovac.
     */
    private void startIrrigation() {

        synchronized (irrigationLock) {

            irrigationGeneration++;

            long currentGeneration = irrigationGeneration;

            try {

                // Aktivujeme pouze pokud zavlaha jeste nebezi.
                if (!irrigationSystem.isActive()) {
                    irrigationSystem.activate();
                }

                // Kontrola vysledneho stavu.
                if (irrigationSystem.hasFault()) {
                    sendFault(FaultType.IRRIGATION_SYSTEM_FAULT);
                    return;
                }

                if (!irrigationSystem.isActive()) {
                    return;
                }

                // Uspesny start nebo opakovany start.
                sendIrrigationStatus();

                // Obnoveni casovace po kazdem startu.
                if (irrigationTimer != null) {
                    irrigationTimer.cancel(false);
                }

                irrigationTimer = scheduler.schedule(
                        () -> automaticStop(currentGeneration),
                        30,
                        TimeUnit.SECONDS
                );

            } catch (Exception e) {
                System.err.println("Irrigation start error: " + e.getMessage());

                if (irrigationSystem.hasFault()) {
                    sendFault(FaultType.IRRIGATION_SYSTEM_FAULT);
                }
            }
        }
    }

    /**
     * Automaticke zastaveni zavlahy po 30 sekundach.
     */
    private void automaticStop(long generation) {

        synchronized (irrigationLock) {

            // Starsi casovac nesmi zastavit nove spustenou zavlahu.
            if (generation != irrigationGeneration) {
                return;
            }

            try {

                if (irrigationSystem.isActive()) {
                    irrigationSystem.deactivate();
                }

                if (irrigationSystem.hasFault()) {
                    sendFault(FaultType.IRRIGATION_SYSTEM_FAULT);
                    return;
                }

                if (!irrigationSystem.isActive()) {
                    sendIrrigationStatus();
                    irrigationTimer = null;
                }

            } catch (Exception e) {
                System.err.println("Automatic irrigation stop error: "
                        + e.getMessage());

                if (irrigationSystem.hasFault()) {
                    sendFault(FaultType.IRRIGATION_SYSTEM_FAULT);
                }
            }
        }
    }

    /**
     * Okamzite zastavi zavlahu.
     */
    private void stopIrrigation() {

        synchronized (irrigationLock) {

            // Zneplatneni pripadneho automatickeho casovace.
            irrigationGeneration++;

            if (irrigationTimer != null) {
                irrigationTimer.cancel(false);
                irrigationTimer = null;
            }

            try {

                if (irrigationSystem.isActive()) {
                    irrigationSystem.deactivate();
                }

                if (irrigationSystem.hasFault()) {
                    sendFault(FaultType.IRRIGATION_SYSTEM_FAULT);
                    return;
                }

                // Odeslani aktualniho stavu i pri opakovanem stop.
                sendIrrigationStatus();

            } catch (Exception e) {
                System.err.println("Irrigation stop error: " + e.getMessage());

                if (irrigationSystem.hasFault()) {
                    sendFault(FaultType.IRRIGATION_SYSTEM_FAULT);
                }
            }
        }
    }

    /**
     * Odesle aktualni stav zavlazovaciho systemu.
     */
    private void sendIrrigationStatus() {

        boolean active = irrigationSystem.isActive();

        publish(
                Config.RESPONSE_STATUS + ";"
                        + (active ? "irrigation_on" : "irrigation_off")
        );
    }

    /**
     * Odesle zpravu o poruse.
     */
    private void sendFault(FaultType faultType) {

        publish(
                Config.RESPONSE_FAULT + ";" + faultType.toString()
        );
    }

    /**
     * Publikuje zpravu na vystupni MQTT topic.
     */
    private void publish(String payload) {

        try {

            if (client != null && client.isConnected()) {

                MqttMessage message = new MqttMessage(
                        payload.getBytes(StandardCharsets.UTF_8)
                );

                message.setQos(1);

                client.publish(Config.TOPIC_OUT, message);
            }

        } catch (MqttException e) {
            System.err.println("MQTT publish error: " + e.getMessage());
        }
    }
}
