
#include <ESP8266WiFi.h>
#include <WiFiClientSecure.h>
#include <ESP8266HTTPClient.h>
#include <WiFiUdp.h>
#include <ArduinoJson.h>
#include <Servo.h>
#include <ctype.h>
#include <stdlib.h>

// =====================================
// WIFI SETTINGS
// =====================================

const char* WIFI_SSID = "YOUR_WIFI_SSID";
const char* WIFI_PASS = "YOUR_WIFI_PASSWORD";

// =====================================
// RUBIKA SETTINGS
// =====================================

const char* BOT_TOKEN = "PASTE_NEW_RUBIKA_BOT_TOKEN_HERE";
const char* CHAT_ID = "PASTE_RUBIKA_CHAT_ID_HERE";

// =====================================
// PIR SENSOR
// =====================================

#define PIR_PIN D5

bool motionLocked = false;
unsigned long lowStartTime = 0;
bool pirWarmupAnnounced = false;

unsigned long pirWarmupStart = 0;
const unsigned long PIR_WARMUP_TIME = 30000;

// =====================================
// SERVO MOTOR S3003
// =====================================

#define SERVO_PIN D6

Servo powerServo;

const int SERVO_HOME_ANGLE = 180;
const int SERVO_PRESS_ANGLE = 134;

const unsigned long SERVO_PRESS_TIME = 700;
const unsigned long SERVO_START_TIME = 300;
const unsigned long SERVO_RETURN_TIME = 500;

bool servoBusy = false;

// =====================================
// WAKE ON LAN
// =====================================

byte pcMac[6] = {
  0x6C, 0x4B, 0x90,
  0x24, 0xAE, 0xF2
};

WiFiUDP udp;

// =====================================
// RUBIKA POLLING
// =====================================

String rubikaOffset = "";

unsigned long lastPollTime = 0;
const unsigned long POLL_INTERVAL = 2000;

// =====================================
// WIFI RECONNECT
// =====================================

unsigned long lastWiFiCheck = 0;
const unsigned long WIFI_CHECK_INTERVAL = 5000;

bool rubikaInitialized = false;

// =====================================
// SERVO SIGNAL OFF
// =====================================

void servoSignalOff() {

  if (powerServo.attached()) {
    powerServo.detach();
  }

  // Keep D6 LOW after detaching servo
  digitalWrite(SERVO_PIN, LOW);
  pinMode(SERVO_PIN, OUTPUT);
}

// =====================================
// RUBIKA POST
// =====================================

bool rubikaPost(
  const String& method,
  const String& payload,
  String& response
) {

  if (WiFi.status() != WL_CONNECTED) {
    Serial.println("WiFi disconnected!");
    return false;
  }

  WiFiClientSecure client;
  client.setInsecure();
  client.setTimeout(7000);

  HTTPClient https;
  https.setTimeout(7000);

  String url = "https://botapi.rubika.ir/v3/";
  url += BOT_TOKEN;
  url += "/";
  url += method;

  if (!https.begin(client, url)) {
    Serial.println("HTTPS begin failed");
    return false;
  }

  https.addHeader(
    "Content-Type",
    "application/json"
  );

  int httpCode = https.POST(payload);
  response = https.getString();

  Serial.print("HTTP Code: ");
  Serial.println(httpCode);

  https.end();

  return httpCode >= 200 && httpCode < 300;
}

// =====================================
// SEND RUBIKA MESSAGE
// =====================================

void sendRubikaText(String message) {

  StaticJsonDocument<512> doc;

  doc["chat_id"] = CHAT_ID;
  doc["text"] = message;

  String payload;
  serializeJson(doc, payload);

  String response;

  if (rubikaPost("sendMessage", payload, response)) {
    Serial.println("Message sent!");
  } else {
    Serial.println("Message failed!");
  }

  Serial.println(response);
}

// =====================================
// PIR STATUS MESSAGES FOR ANDROID APP
// =====================================

void sendPirState(bool motionDetected) {
  if (motionDetected) {
    sendRubikaText(
      "PIR|ON\nهشدار! حرکت در محل تشخیص داده شد."
    );
  } else {
    sendRubikaText(
      "PIR|OFF\nسنسور PIR فعال است؛ حرکتی تشخیص داده نمی‌شود."
    );
  }
}

void sendPirWaiting() {
  sendRubikaText(
    "PIR|WAIT\nسنسور PIR در حال آماده‌سازی است."
  );
}

// =====================================
// SERVO POWER BUTTON
// =====================================

void pressLaptopPowerButton() {

  Serial.println("POWER COMMAND RECEIVED");

  if (servoBusy) {
    Serial.println("Servo is busy!");
    return;
  }

  servoBusy = true;

  // Attach servo ONLY after POWER command
  Serial.println("Attaching servo");

  powerServo.attach(
    SERVO_PIN,
    500,
    2500
  );

  if (!powerServo.attached()) {

    Serial.println("Servo attach failed!");

    servoSignalOff();
    servoBusy = false;

    sendRubikaText(
      "خطا در فعال سازی سروموتور."
    );

    return;
  }

  // Set initial position
  Serial.println("Moving to HOME 180");

  powerServo.write(SERVO_HOME_ANGLE);

  delay(SERVO_START_TIME);

  // Press position
  Serial.println("Moving to PRESS 165");

  powerServo.write(SERVO_PRESS_ANGLE);

  delay(SERVO_PRESS_TIME);

  // Return to home
  Serial.println("Returning to HOME 180");

  powerServo.write(SERVO_HOME_ANGLE);

  delay(SERVO_RETURN_TIME);

  // Stop sending servo pulses
  servoSignalOff();

  servoBusy = false;

  Serial.println("Servo operation completed");

  sendRubikaText(
    "فرمان فشار دکمه پاور اجرا شد."
  );
}

// =====================================
// WAKE ON LAN PACKET - MULTIPLE PCs
// =====================================

bool parseMacAddress(String rawMac, byte outputMac[6]) {
  rawMac.trim();
  rawMac.replace(":", "");
  rawMac.replace("-", "");
  rawMac.replace(".", "");
  if (rawMac.length() != 12) return false;

  for (int i = 0; i < 6; i++) {
    char high = rawMac[i * 2];
    char low = rawMac[i * 2 + 1];
    if (!isxdigit((unsigned char)high) || !isxdigit((unsigned char)low)) {
      return false;
    }
    char pair[3] = { high, low, '\0' };
    outputMac[i] = (byte)strtoul(pair, nullptr, 16);
  }
  return true;
}

void sendWakePacketForMac(const byte targetMac[6], const String& deviceName) {
  if (WiFi.status() != WL_CONNECTED) {
    Serial.println("WiFi unavailable!");
    sendRubikaText("خطا: اتصال WiFi برقرار نیست.");
    return;
  }

  IPAddress localIP = WiFi.localIP();
  IPAddress subnet = WiFi.subnetMask();
  IPAddress broadcastIP;
  for (int i = 0; i < 4; i++) {
    broadcastIP[i] = localIP[i] | (255 - subnet[i]);
  }

  byte packet[102];
  for (int i = 0; i < 6; i++) packet[i] = 0xFF;
  for (int i = 0; i < 16; i++) {
    for (int j = 0; j < 6; j++) {
      packet[6 + i * 6 + j] = targetMac[j];
    }
  }

  Serial.print("Sending WOL to ");
  Serial.print(deviceName);
  Serial.print(" MAC: ");
  for (int i = 0; i < 6; i++) {
    if (i) Serial.print(":");
    if (targetMac[i] < 16) Serial.print("0");
    Serial.print(targetMac[i], HEX);
  }
  Serial.print(" Broadcast IP: ");
  Serial.println(broadcastIP);

  for (int i = 0; i < 3; i++) {
    udp.beginPacket(broadcastIP, 9);
    udp.write(packet, sizeof(packet));
    udp.endPacket();
    delay(100);
  }

  Serial.println("WOL packet sent!");
  String message = "فرمان Wake-on-LAN برای ";
  message += deviceName;
  message += " ارسال شد.";
  sendRubikaText(message);
}

// Default WOL command targets the Lenovo computer MAC configured above.
void sendWakePacket() {
  sendWakePacketForMac(pcMac, "کامپیوتر LENOVO");
}

// =====================================
// PROCESS RUBIKA MESSAGE
// =====================================

void processRubikaCommand(
  String chatId,
  String command
) {

  if (chatId != String(CHAT_ID)) {
    Serial.println("Unauthorized chat!");
    return;
  }

  command.trim();
  command.toUpperCase();

  Serial.print("Received command: ");
  Serial.println(command);

  // Return the current PIR state when the Android app reconnects.
  if (command == "STATUS" || command == "/STATUS" || command == "وضعیت") {
    if (millis() - pirWarmupStart < PIR_WARMUP_TIME) {
      sendPirWaiting();
    } else {
      bool currentMotion = (digitalRead(PIR_PIN) == HIGH) || motionLocked;
      sendPirState(currentMotion);
    }
    return;
  }

  // SERVO COMMAND
  if (
    command == "POWER" ||
    command == "/POWER" ||
    command == "PRESS" ||
    command == "/PRESS" ||
    command == "پاور" ||
    command == "دکمه" ||
    command == "فشار"
  ) {

    pressLaptopPowerButton();
    return;
  }

  // Multi-computer WOL protocol from the Android app:
  // WOL <MAC>  -> LENOVO
  // WOL2 <MAC> -> HP
  // WOL3 <MAC> -> Additional computer
  // Older WOL1-MAC / WOL2-MAC / WOL3-MAC messages remain supported.
  String wolCommand = command;
  if (wolCommand.startsWith("/")) {
    wolCommand.remove(0, 1);
  }

  int separator = wolCommand.indexOf(' ');
  if (separator < 0) separator = wolCommand.indexOf('-');

  String commandName = separator >= 0 ? wolCommand.substring(0, separator) : wolCommand;
  String macText = separator >= 0 ? wolCommand.substring(separator + 1) : "";

  // Backward compatibility: WOL1 is an alias for the Lenovo WOL command.
  if (commandName == "WOL1") commandName = "WOL";

  if (commandName == "WOL" || commandName == "WOL2" || commandName == "WOL3") {
    if (macText.length() == 0) {
      if (commandName == "WOL") {
        // Plain WOL keeps working with the Lenovo MAC configured in pcMac.
        sendWakePacket();
      } else {
        sendRubikaText("برای " + commandName + " باید MAC را همراه فرمان بفرستی؛ نمونه: " + commandName + " AA:BB:CC:DD:EE:FF");
      }
      return;
    }

    byte targetMac[6];
    if (!parseMacAddress(macText, targetMac)) {
      sendRubikaText("خطا: فرمت MAC نامعتبر است. نمونه: WOL2 AA:BB:CC:DD:EE:FF");
      return;
    }

    String deviceName = "کامپیوتر LENOVO";
    if (commandName == "WOL2") deviceName = "کامپیوتر HP";
    else if (commandName == "WOL3") deviceName = "کامپیوتر اضافه";

    sendWakePacketForMac(targetMac, deviceName);
    return;
  }

  // Legacy spoken command still targets the Lenovo computer.
  if (command == "روشن") {
    sendWakePacket();
    return;
  }

  Serial.println("Unknown command");
}

// =====================================
// GET RUBIKA UPDATES
// =====================================

// Returns true when the HTTP/API response was processed successfully.
// hasMore becomes true only when this batch contained updates and the
// server supplied a new offset, meaning another batch may be waiting.
bool pollRubika(bool processMessages, bool* hasMore = nullptr) {

  if (hasMore != nullptr) {
    *hasMore = false;
  }

  if (WiFi.status() != WL_CONNECTED) {
    return false;
  }

  String previousOffset = rubikaOffset;

  StaticJsonDocument<256> requestDoc;
  requestDoc["limit"] = 10;

  if (rubikaOffset.length() > 0) {
    requestDoc["offset_id"] = rubikaOffset;
  }

  String payload;
  serializeJson(requestDoc, payload);

  String response;

  if (!rubikaPost("getUpdates", payload, response)) {
    Serial.println("getUpdates failed!");
    return false;
  }

  DynamicJsonDocument doc(8192);
  DeserializationError error = deserializeJson(doc, response);

  if (error) {
    Serial.print("JSON error: ");
    Serial.println(error.c_str());
    return false;
  }

  if (doc["status"] != "OK") {
    Serial.println("Rubika API error!");
    return false;
  }

  JsonObject data = doc["data"].as<JsonObject>();

  if (data.isNull()) {
    data = doc.as<JsonObject>();
  }

  JsonArray updates = data["updates"].as<JsonArray>();
  size_t updateCount = updates.size();

  // During normal operation, process new commands.
  // During startup, processMessages=false, so old commands are discarded.
  if (processMessages) {
    for (JsonObject update : updates) {
      String updateType = update["type"] | "";

      if (updateType.length() > 0 && updateType != "NewMessage") {
        continue;
      }

      String chatId = update["chat_id"] | "";
      String message = update["new_message"]["text"] | "";

      if (message.length() > 0) {
        processRubikaCommand(chatId, message);
      }
    }
  } else if (updateCount > 0) {
    Serial.print("Discarding old Rubika updates: ");
    Serial.println((unsigned int)updateCount);
  }

  String nextOffset = data["next_offset_id"] | "";

  if (nextOffset.length() > 0) {
    rubikaOffset = nextOffset;
    Serial.println("Rubika offset updated");
  }

  // Continue draining only if this batch had updates and the offset moved.
  if (
    hasMore != nullptr &&
    updateCount > 0 &&
    rubikaOffset.length() > 0 &&
    rubikaOffset != previousOffset
  ) {
    *hasMore = true;
  }

  return true;
}

// =====================================
// INITIALIZE RUBIKA
// =====================================

void initializeRubika() {

  Serial.println("Initializing Rubika...");
  Serial.println("Discarding old messages; commands will not run.");

  // Drain queued updates in batches of 10 without executing any command.
  // The limit prevents an endless loop if the API keeps returning updates.
  const int MAX_STARTUP_BATCHES = 50;
  bool moreOldUpdates = false;

  for (int batch = 0; batch < MAX_STARTUP_BATCHES; batch++) {

    bool requestOK = pollRubika(false, &moreOldUpdates);

    if (!requestOK) {
      Serial.println("Could not finish clearing old updates.");
      return;
    }

    if (!moreOldUpdates) {
      break;
    }

    delay(100);
  }

  if (moreOldUpdates) {
    Serial.println("Old update queue is still large; startup drain will retry.");
    return;
  }

  rubikaInitialized = true;
  Serial.println("Rubika ready! Only messages received from now on will run.");
}


// =====================================
// CONNECT WIFI
// =====================================

void connectWiFi() {

  WiFi.mode(WIFI_STA);
  WiFi.setSleepMode(WIFI_NONE_SLEEP);

  WiFi.begin(WIFI_SSID, WIFI_PASS);

  Serial.print("Connecting to WiFi");

  unsigned long startTime = millis();

  while (
    WiFi.status() != WL_CONNECTED &&
    millis() - startTime < 30000
  ) {

    delay(500);
    Serial.print(".");
  }

  Serial.println();

  if (WiFi.status() == WL_CONNECTED) {

    Serial.println("WiFi Connected!");

    Serial.print("IP: ");
    Serial.println(WiFi.localIP());

    IPAddress localIP = WiFi.localIP();
    IPAddress subnet = WiFi.subnetMask();

    IPAddress broadcastIP;

    for (int i = 0; i < 4; i++) {
      broadcastIP[i] =
        localIP[i] | (255 - subnet[i]);
    }

    Serial.print("Broadcast: ");
    Serial.println(broadcastIP);

  } else {

    Serial.println("WiFi connection failed!");
  }
}

// =====================================
// SETUP
// =====================================

void setup() {

  // IMPORTANT:
  // Set servo signal LOW immediately.
  // Do not attach servo during startup.

  digitalWrite(SERVO_PIN, LOW);
  pinMode(SERVO_PIN, OUTPUT);

  servoSignalOff();

  Serial.begin(115200);

  Serial.println();
  Serial.println("Wemos Smart Controller");

  Serial.println("Servo disabled at startup.");

  pinMode(PIR_PIN, INPUT);

  // Connect WiFi
  connectWiFi();

  udp.begin(9);

  // Initialize Rubika
  if (WiFi.status() == WL_CONNECTED) {

    initializeRubika();

    sendRubikaText(
      "سیستم Wemos فعال شد."
    );
  }

  // Start PIR warmup
  pirWarmupStart = millis();

  Serial.println("PIR warming up...");
  Serial.println("SYSTEM READY");
}

// =====================================
// MAIN LOOP
// =====================================

void loop() {

  // WIFI RECONNECT

  if (
    WiFi.status() != WL_CONNECTED &&
    millis() - lastWiFiCheck >= WIFI_CHECK_INTERVAL
  ) {

    lastWiFiCheck = millis();

    Serial.println("Trying WiFi reconnect...");

    WiFi.reconnect();
  }

  // RUBIKA RECONNECT

  if (
    WiFi.status() == WL_CONNECTED &&
    !rubikaInitialized
  ) {

    initializeRubika();

    sendRubikaText(
      "اتصال WiFi و روبیکا برقرار شد."
    );
  }

  // PIR SENSOR

  bool pirReadyNow =
    millis() - pirWarmupStart >= PIR_WARMUP_TIME;

  if (pirReadyNow && !pirWarmupAnnounced) {

    pirWarmupAnnounced = true;
    bool initialMotion = digitalRead(PIR_PIN) == HIGH;
    motionLocked = initialMotion;
    lowStartTime = 0;

    Serial.println("PIR warmup completed.");
    sendPirState(initialMotion);
  }

  if (pirReadyNow) {

    int motion = digitalRead(PIR_PIN);

    if (motion == HIGH) {

      lowStartTime = 0;

      if (!motionLocked) {

        motionLocked = true;

        Serial.println("Motion Detected!");
        sendPirState(true);
      }

    } else {

      if (motionLocked) {

        if (lowStartTime == 0) {
          lowStartTime = millis();
        }

        if (
          millis() - lowStartTime >= 3000
        ) {

          motionLocked = false;
          lowStartTime = 0;

          Serial.println("PIR Ready Again");
          sendPirState(false);
        }
      }
    }
  }

  // RUBIKA COMMAND CHECK

  if (
    millis() - lastPollTime >= POLL_INTERVAL
  ) {

    lastPollTime = millis();

    pollRubika(true);
  }

  delay(50);
}
