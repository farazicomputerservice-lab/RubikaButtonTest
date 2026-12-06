#pragma once

// Copy this file to WemosLocalConfig.h in the SAME folder as the .ino sketch.
// Fill in local values. Keep WemosLocalConfig.h out of GitHub and do not share it.

#define WEMOS_WIFI_SSID "YOUR_WIFI_SSID"
#define WEMOS_WIFI_PASSWORD "YOUR_WIFI_PASSWORD"
#define WEMOS_RUBIKA_BOT_TOKEN "PASTE_NEW_RUBIKA_BOT_TOKEN_HERE"
#define WEMOS_RUBIKA_CHAT_ID "PASTE_RUBIKA_CHAT_ID_HERE"

// Generate once with WindowsAgent/Generate-Key.ps1.
// Use this exact same key when installing the Windows Agent on all three PCs.
#define WEMOS_PC_AGENT_SHARED_KEY "PASTE_SAME_BASE64_KEY_HERE"
