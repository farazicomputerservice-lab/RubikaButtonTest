
#include <ESP8266WiFi.h>
#include <ESP8266Ping.h>
#include <WiFiClientSecure.h>
#include <ESP8266HTTPClient.h>
#include <WiFiUdp.h>
#include <ArduinoJson.h>
#include <Servo.h>
#include <ctype.h>
#include <stdlib.h>
#include <string.h>
#include "WemosLocalConfig.h"

// =====================================
// WIFI SETTINGS
// =====================================

const char* WIFI_SSID = WEMOS_WIFI_SSID;
const char* WIFI_PASS = WEMOS_WIFI_PASSWORD;

// =====================================
// RUBIKA SETTINGS
// =====================================

const char* BOT_TOKEN = WEMOS_RUBIKA_BOT_TOKEN;
const char* CHAT_ID = WEMOS_RUBIKA_CHAT_ID;

// The same random Base64 key is entered into WindowsAgent on all three PCs.
const char* PC_COMMAND_KEY = WEMOS_PC_AGENT_SHARED_KEY;
const uint16_t PC_AGENT_PORT = 8765;

const IPAddress PC_AGENT_IPS[] = {
  IPAddress(192, 168, 1, 102), // LAPTOP_LENOVO
  IPAddress(192, 168, 1, 109), // LENOVO_PC
  IPAddress(192, 168, 1, 103)  // HP_PC
};
const char* PC_AGENT_IDS[] = {
  "LAPTOP_LENOVO", "LENOVO_PC", "HP_PC"
};
const char* PC_AGENT_LABELS[] = {
  "لپ‌تاپ LENOVO", "کامپیوتر LENOVO", "کامپیوتر HP"
};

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

// The Lenovo laptop is powered by the D6 servo, not WOL.
// Desktop WOL commands must include the desktop's actual MAC address.
WiFiUDP udp;

// Fixed LAN addresses observed on the user's router. Reserve these addresses
// in DHCP so the Wemos can continue monitoring the same devices.
// Hostname-first checks. Windows may resolve single-label names through LLMNR,
// while .local names use mDNS. Reserved router IPs are retained as a fallback.
struct PcProbe {
  const char* id;
  const char* label;
  const char* hostName;
  IPAddress fallbackIp;
  IPAddress resolvedIp;
  unsigned long resolvedAt;
  bool resolutionCached;
  bool known;
  bool online;
  bool candidate;
  uint8_t candidateCount;
};

PcProbe monitoredDevices[] = {
  {"LAPTOP_LENOVO", "لپ‌تاپ LENOVO", "LENOVO-LAPTOP.local", IPAddress(192, 168, 1, 102), IPAddress(0, 0, 0, 0), 0, false, false, false, false, 0},
  {"LENOVO_PC", "کامپیوتر LENOVO", "FARAZIPCSERVICE", IPAddress(192, 168, 1, 109), IPAddress(0, 0, 0, 0), 0, false, false, false, false, 0},
  {"HP_PC", "کامپیوتر HP", "HP3", IPAddress(192, 168, 1, 103), IPAddress(0, 0, 0, 0), 0, false, false, false, false, 0}
};

WiFiUDP llmnrUdp;
WiFiUDP mdnsQueryUdp;
bool llmnrSocketReady = false;
bool mdnsSocketReady = false;
uint16_t llmnrQuerySequence = 0;
const unsigned long HOST_RESOLUTION_CACHE_MS = 60000;
const uint16_t LLMNR_QUERY_TIMEOUT_MS = 500;
const uint16_t MDNS_QUERY_TIMEOUT_MS = 450;

const uint8_t MONITORED_DEVICE_COUNT = sizeof(monitoredDevices) / sizeof(monitoredDevices[0]);
const unsigned long PC_PING_SLOT_MS = 2500; // one host per slot; full scan is about 7.5 seconds
unsigned long lastPcPingAt = 0;
uint8_t nextPcToPing = 0;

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
// HOSTNAME RESOLUTION: mDNS + LLMNR
// =====================================

uint16_t readNetU16(const uint8_t* data, size_t offset) {
  return ((uint16_t)data[offset] << 8) | data[offset + 1];
}

size_t skipDnsName(const uint8_t* data, size_t length, size_t offset) {
  size_t pos = offset;
  while (pos < length) {
    uint8_t labelLength = data[pos];
    if (labelLength == 0) return pos + 1;
    if ((labelLength & 0xC0) == 0xC0) {
      return (pos + 2 <= length) ? pos + 2 : 0;
    }
    if ((labelLength & 0xC0) != 0 || pos + 1 + labelLength > length) return 0;
    pos += 1 + labelLength;
  }
  return 0;
}

bool extractDnsARecord(const uint8_t* data, size_t length, uint16_t expectedId,
                       bool checkId, IPAddress& result) {
  if (length < 12) return false;
  if (checkId && readNetU16(data, 0) != expectedId) return false;

  uint16_t flags = readNetU16(data, 2);
  if ((flags & 0x8000) == 0 || (flags & 0x000F) != 0) return false;

  uint16_t questionCount = readNetU16(data, 4);
  uint16_t answerCount = readNetU16(data, 6);
  size_t pos = 12;

  for (uint16_t q = 0; q < questionCount; ++q) {
    pos = skipDnsName(data, length, pos);
    if (pos == 0 || pos + 4 > length) return false;
    pos += 4;
  }

  for (uint16_t a = 0; a < answerCount; ++a) {
    pos = skipDnsName(data, length, pos);
    if (pos == 0 || pos + 10 > length) return false;

    uint16_t recordType = readNetU16(data, pos);
    uint16_t recordClass = readNetU16(data, pos + 2);
    uint16_t dataLength = readNetU16(data, pos + 8);
    pos += 10;
    if (pos + dataLength > length) return false;

    if (recordType == 1 && (recordClass & 0x7FFF) == 1 && dataLength == 4) {
      result = IPAddress(data[pos], data[pos + 1], data[pos + 2], data[pos + 3]);
      return result[0] != 0;
    }
    pos += dataLength;
  }
  return false;
}

bool buildDnsAQuery(const String& host, uint8_t* packet, size_t capacity,
                    size_t& packetLength, uint16_t queryId) {
  if (capacity < 32 || host.length() == 0 || host.length() > 220) return false;
  memset(packet, 0, capacity);
  packet[0] = (uint8_t)(queryId >> 8);
  packet[1] = (uint8_t)(queryId & 0xFF);
  packet[5] = 1; // QDCOUNT = 1

  size_t pos = 12;
  int labelStart = 0;
  while (labelStart < (int)host.length()) {
    int dot = host.indexOf('.', labelStart);
    int labelEnd = (dot < 0) ? host.length() : dot;
    int labelLength = labelEnd - labelStart;
    if (labelLength <= 0 || labelLength > 63 || pos + 1 + labelLength + 5 > capacity) return false;
    packet[pos++] = (uint8_t)labelLength;
    for (int i = labelStart; i < labelEnd; ++i) packet[pos++] = (uint8_t)host[i];
    if (dot < 0) break;
    labelStart = dot + 1;
  }
  packet[pos++] = 0;
  packet[pos++] = 0; packet[pos++] = 1; // QTYPE A
  packet[pos++] = 0; packet[pos++] = 1; // QCLASS IN
  packetLength = pos;
  return true;
}

void drainUdpSocket(WiFiUDP& socket) {
  while (socket.parsePacket() > 0) {
    while (socket.available()) socket.read();
  }
}

bool queryMulticastA(WiFiUDP& socket, const IPAddress& multicast,
                     uint16_t port, const String& host, uint16_t timeoutMs,
                     bool checkTransactionId, IPAddress& result) {
  uint16_t queryId = checkTransactionId
      ? (uint16_t)(micros() ^ ESP.getChipId() ^ (++llmnrQuerySequence))
      : 0;
  uint8_t query[256];
  size_t queryLength = 0;
  if (!buildDnsAQuery(host, query, sizeof(query), queryLength, queryId)) return false;

  drainUdpSocket(socket);
  if (!socket.beginPacket(multicast, port)) return false;
  socket.write(query, queryLength);
  if (socket.endPacket() != 1) return false;

  unsigned long startedAt = millis();
  while (millis() - startedAt < timeoutMs) {
    int packetSize = socket.parsePacket();
    if (packetSize > 0) {
      uint8_t response[512];
      int bytesRead = socket.read(response, min(packetSize, (int)sizeof(response)));
      while (socket.available()) socket.read();
      if (bytesRead > 0 && extractDnsARecord(response, (size_t)bytesRead,
                                               queryId, checkTransactionId, result)) {
        return true;
      }
    }
    delay(5);
    yield();
  }
  return false;
}

void beginNameResolutionSockets() {
  if (WiFi.status() != WL_CONNECTED) return;
  const IPAddress llmnrGroup(224, 0, 0, 252);
  const IPAddress mdnsGroup(224, 0, 0, 251);
  if (!llmnrSocketReady) {
    llmnrSocketReady = (llmnrUdp.beginMulticast(WiFi.localIP(), llmnrGroup, 5355) == 1);
    Serial.println(llmnrSocketReady ? "LLMNR listener ready on UDP 5355" : "LLMNR socket unavailable");
  }
  if (!mdnsSocketReady) {
    mdnsSocketReady = (mdnsQueryUdp.beginMulticast(WiFi.localIP(), mdnsGroup, 5353) == 1);
    Serial.println(mdnsSocketReady ? "mDNS listener ready on UDP 5353" : "mDNS socket unavailable");
  }
}

bool resolvePcHostname(const char* hostName, IPAddress& result, String& method) {
  String host(hostName);
  host.trim();
  String shortName = host;
  if (shortName.endsWith(".local")) shortName.remove(shortName.length() - 6);

  const IPAddress mdnsGroup(224, 0, 0, 251);
  const IPAddress llmnrGroup(224, 0, 0, 252);

  // .local names are resolved through mDNS (224.0.0.251:5353).
  if (host.endsWith(".local") && mdnsSocketReady &&
      queryMulticastA(mdnsQueryUdp, mdnsGroup, 5353, host,
                      MDNS_QUERY_TIMEOUT_MS, false, result)) {
    method = "mDNS";
    return true;
  }

  // Windows single-label names commonly resolve through LLMNR
  // (224.0.0.252:5355), which is distinct from ordinary DNS.
  if (llmnrSocketReady &&
      queryMulticastA(llmnrUdp, llmnrGroup, 5355, shortName,
                      LLMNR_QUERY_TIMEOUT_MS, true, result)) {
    method = "LLMNR";
    return true;
  }

  // Some Windows installations also announce single-label names as .local.
  if (!host.endsWith(".local") && mdnsSocketReady &&
      queryMulticastA(mdnsQueryUdp, mdnsGroup, 5353, host + ".local",
                      MDNS_QUERY_TIMEOUT_MS, false, result)) {
    method = "mDNS (.local)";
    return true;
  }

  // Last hostname attempt through the router's ordinary DNS resolver.
  if (!host.endsWith(".local") && WiFi.hostByName(host.c_str(), result) == 1 && result[0] != 0) {
    method = "DNS";
    return true;
  }
  return false;
}

IPAddress resolveDeviceAddress(PcProbe& device) {
  unsigned long now = millis();
  if (device.resolutionCached && now - device.resolvedAt < HOST_RESOLUTION_CACHE_MS) {
    return device.resolvedIp;
  }

  IPAddress resolved(0, 0, 0, 0);
  String method;
  if (resolvePcHostname(device.hostName, resolved, method)) {
    device.resolvedIp = resolved;
    Serial.print("Resolved "); Serial.print(device.hostName);
    Serial.print(" via "); Serial.print(method);
    Serial.print(" -> "); Serial.println(resolved);
  } else {
    // The TP-Link DHCP table has static reservations for these exact addresses.
    // This fallback keeps monitoring reliable when Windows LLMNR/mDNS is blocked.
    device.resolvedIp = device.fallbackIp;
    method = "DHCP reservation fallback";
    Serial.print("Hostname lookup failed for "); Serial.print(device.hostName);
    Serial.print("; using reserved IP "); Serial.println(device.fallbackIp);
  }
  device.resolvedAt = now;
  device.resolutionCached = true;
  return device.resolvedIp;
}

// Publish a machine-readable status marker so the Android app can update
// each device card from the Rubika chat history and live message stream.
void sendPcStatus(uint8_t index) {
  if (index >= MONITORED_DEVICE_COUNT) return;
  PcProbe& device = monitoredDevices[index];
  String message = "PCSTATE|";
  message += device.id;
  message += device.online ? "|ONLINE\n" : "|OFFLINE\n";
  message += device.label;
  message += " (";
  message += device.hostName;
  message += " - ";
  message += device.resolvedIp.toString();
  message += ")";
  message += device.online ? " پاسخ Ping داد؛ دستگاه در شبکه آنلاین است."
                           : " به Ping پاسخ نمی‌دهد؛ دستگاه آفلاین یا پاسخ ICMP مسدود است.";
  sendRubikaText(message);
}

void checkPcStatus(uint8_t index, bool forceReport = false) {
  if (index >= MONITORED_DEVICE_COUNT || WiFi.status() != WL_CONNECTED) return;
  PcProbe& device = monitoredDevices[index];
  IPAddress targetIp = resolveDeviceAddress(device);
  bool result = Ping.ping(targetIp, 1);
  bool shouldReport = forceReport;

  if (!device.known) {
    device.known = true;
    device.online = result;
    device.candidateCount = 0;
    shouldReport = true;
  } else if (result == device.online) {
    device.candidateCount = 0;
  } else {
    // Require two consecutive opposite results to avoid false transitions
    // caused by one dropped ICMP packet.
    if (device.candidate == result) {
      if (device.candidateCount < 2) device.candidateCount++;
    } else {
      device.candidate = result;
      device.candidateCount = 1;
    }
    if (device.candidateCount >= 2) {
      device.online = result;
      device.candidateCount = 0;
      shouldReport = true;
    }
  }

  if (shouldReport) {
    Serial.print(device.label);
    Serial.println(device.online ? " ONLINE" : " OFFLINE/NO PING");
    sendPcStatus(index);
  }
}

void pingNextComputer() {
  if (WiFi.status() != WL_CONNECTED || !rubikaInitialized) return;
  unsigned long now = millis();
  if (now - lastPcPingAt < PC_PING_SLOT_MS) return;
  lastPcPingAt = now;
  checkPcStatus(nextPcToPing, false);
  nextPcToPing = (nextPcToPing + 1) % MONITORED_DEVICE_COUNT;
}

void reportAllComputerStates() {
  for (uint8_t i = 0; i < MONITORED_DEVICE_COUNT; i++) {
    checkPcStatus(i, true);
    delay(80);
  }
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

// Do not use the former laptop MAC as a desktop WOL default.
// The Android app sends the configured desktop MAC with WOL/WOL2.
void sendWakePacket() {
  sendRubikaText("فرمان WOL بدون MAC پذیرفته نشد. برای روشن‌کردن کامپیوتر LENOVO، MAC دسکتاپ را همراه فرمان WOL بفرست.");
}

// =====================================
// AUTHENTICATED WINDOWS SHUTDOWN AGENT
// =====================================

bool sendWindowsPowerRequest(uint8_t deviceIndex, bool cancelShutdown) {
  if (deviceIndex >= 3) return false;

  if (WiFi.status() != WL_CONNECTED) {
    sendRubikaText(String("PC_POWER|") + PC_AGENT_IDS[deviceIndex] + "|ERROR|WiFi_DISCONNECTED\nاتصال Wi-Fi برقرار نیست.");
    return false;
  }

  String key = String(PC_COMMAND_KEY);
  if (key.length() < 40 || key == "PASTE_SAME_BASE64_KEY_HERE") {
    sendRubikaText(String("PC_POWER|") + PC_AGENT_IDS[deviceIndex] + "|ERROR|KEY_NOT_CONFIGURED\nکلید امنیتی سرویس ویندوز در فریمور تنظیم نشده است.");
    return false;
  }

  WiFiClient client;
  HTTPClient http;
  http.setTimeout(5000);
  String url = "http://";
  url += PC_AGENT_IPS[deviceIndex].toString();
  url += ":";
  url += String(PC_AGENT_PORT);
  url += cancelShutdown ? "/api/cancel" : "/api/shutdown";

  if (!http.begin(client, url)) {
    sendRubikaText(String("PC_POWER|") + PC_AGENT_IDS[deviceIndex] + "|ERROR|HTTP_BEGIN_FAILED\nارتباط با سرویس ویندوز برقرار نشد.");
    return false;
  }

  http.addHeader("Content-Type", "application/json");
  http.addHeader("X-PC-Command-Key", key);

  StaticJsonDocument<192> doc;
  doc["deviceId"] = PC_AGENT_IDS[deviceIndex];
  if (!cancelShutdown) doc["delaySeconds"] = 30;
  String payload;
  serializeJson(doc, payload);

  int httpCode = http.POST(payload);
  String response = http.getString();
  http.end();

  String marker = "PC_POWER|";
  marker += PC_AGENT_IDS[deviceIndex];
  marker += "|";

  if (!cancelShutdown && httpCode >= 200 && httpCode < 300) {
    marker += "SHUTDOWN_SCHEDULED|accepted_";
    marker += String(millis());
    marker += "\n";
    marker += "فرمان خاموش شدن ";
    marker += PC_AGENT_LABELS[deviceIndex];
    marker += " پذیرفته شد؛ ویندوز ۳۰ ثانیه دیگر خاموش می‌شود.";
    sendRubikaText(marker);
    return true;
  }

  if (cancelShutdown && httpCode >= 200 && httpCode < 300) {
    marker += "SHUTDOWN_CANCELLED|accepted_";
    marker += String(millis());
    marker += "\n";
    marker += "فرمان خاموشی ";
    marker += PC_AGENT_LABELS[deviceIndex];
    marker += " لغو شد.";
    sendRubikaText(marker);
    return true;
  }

  String errorCode = httpCode > 0 ? String("HTTP_") + String(httpCode) : String("NETWORK_") + String(httpCode);
  marker += "ERROR|";
  marker += errorCode;
  marker += "\n";
  marker += cancelShutdown ? "لغو خاموشی " : "خاموش کردن ";
  marker += PC_AGENT_LABELS[deviceIndex];
  marker += " ناموفق بود. سرویس ویندوز، IP و کلید امنیتی را بررسی کن.";
  if (response.length() > 0) {
    marker += " پاسخ: ";
    marker += response.substring(0, 100);
  }
  sendRubikaText(marker);
  return false;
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
    reportAllComputerStates();
    return;
  }

  // Shutdown/cancel commands are sent by the Android user-account session.
  // SHUTDOWN1 = laptop, SHUTDOWN2 = Lenovo desktop, SHUTDOWN3 = HP.
  // CANCEL1/2/3 abort a pending Windows shutdown countdown.
  String simpleCommand = command;
  if (simpleCommand.startsWith("/")) simpleCommand.remove(0, 1);
  if (simpleCommand == "SHUTDOWN1") { sendWindowsPowerRequest(0, false); return; }
  if (simpleCommand == "SHUTDOWN2") { sendWindowsPowerRequest(1, false); return; }
  if (simpleCommand == "SHUTDOWN3") { sendWindowsPowerRequest(2, false); return; }
  if (simpleCommand == "CANCEL1") { sendWindowsPowerRequest(0, true); return; }
  if (simpleCommand == "CANCEL2") { sendWindowsPowerRequest(1, true); return; }
  if (simpleCommand == "CANCEL3") { sendWindowsPowerRequest(2, true); return; }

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
  Serial.println("Wemos Network Controller v3.1 - Hostname Monitor");

  Serial.println("Servo disabled at startup.");

  pinMode(PIR_PIN, INPUT);

  // Connect WiFi
  connectWiFi();

  udp.begin(9);
  beginNameResolutionSockets();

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
    llmnrUdp.stop();
    mdnsQueryUdp.stop();
    llmnrSocketReady = false;
    mdnsSocketReady = false;
    WiFi.reconnect();
  }

  // Reopen local hostname-resolution sockets after Wi-Fi reconnect.
  if (WiFi.status() == WL_CONNECTED && (!llmnrSocketReady || !mdnsSocketReady)) {
    beginNameResolutionSockets();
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

  // Monitor the three known LAN devices. One ICMP probe is sent per slot;
  // state messages are sent to Rubika only at startup or after a stable change.
  pingNextComputer();

  // RUBIKA COMMAND CHECK

  if (
    millis() - lastPollTime >= POLL_INTERVAL
  ) {

    lastPollTime = millis();

    pollRubika(true);
  }

  delay(50);
}
