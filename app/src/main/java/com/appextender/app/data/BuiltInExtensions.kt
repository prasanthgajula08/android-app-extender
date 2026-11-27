package com.appextender.app.data

import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.SettingDefinition
import com.appextender.app.model.SettingType

object BuiltInExtensions {

    const val DOOMSCROLL_ID = "doomscroll-speedometer"

    val catalog: List<ExtensionManifest> = listOf(
        doomscrollSpeedometer()
    )

    fun doomscrollSpeedometer(): ExtensionManifest = ExtensionManifest(
        id = DOOMSCROLL_ID,
        name = "Doomscroll Speedometer",
        version = "1.1.1",
        author = "AppExtender",
        description = "Wraps a pure OLED Dynamic Island directly around your Pixel camera punch-hole showing live session time on the left wing and swipe count on the right wing across X, Instagram, YouTube, TikTok, Reddit, Threads, and Facebook. Persists across app updates & restarts.",
        category = "Wellbeing",
        accentColorHex = "#10B981",
        targetPackages = listOf(
            "com.twitter.android",
            "com.instagram.android",
            "com.google.android.youtube",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.reddit.frontpage",
            "com.facebook.katana",
            "com.instagram.barcelona"
        ),
        permissions = listOf("ui.read", "overlay.draw", "storage"),
        settingsSchema = listOf(
            SettingDefinition(
                key = "dailyCumulativeMode",
                title = "Track Daily Total Per App",
                description = "ON: keeps counting your cumulative daily time & swipes per app all day. OFF: resets per session after 2 min away.",
                type = SettingType.TOGGLE,
                defaultValue = "true"
            ),
            SettingDefinition(
                key = "sessionLimitMin",
                title = "Limit Alert (minutes)",
                description = "Dynamic Island shifts emerald → amber (70%) → red and expands when you cross this limit.",
                type = SettingType.SLIDER,
                defaultValue = "15",
                min = 1f,
                max = 90f,
                step = 1f
            ),
            SettingDefinition(
                key = "showAfterSeconds",
                title = "Show Island After (seconds)",
                description = "Keep quick checks invisible by delaying the island (0 = show immediately).",
                type = SettingType.SLIDER,
                defaultValue = "0",
                min = 0f,
                max = 120f,
                step = 5f
            ),
            SettingDefinition(
                key = "verticalOffsetDp",
                title = "Camera Alignment Fine-Tune (dp)",
                description = "Nudge the island slightly up (-) or down (+) around your camera hole if needed.",
                type = SettingType.SLIDER,
                defaultValue = "0",
                min = -12f,
                max = 16f,
                step = 1f
            ),
            SettingDefinition(
                key = "pillPosition",
                title = "Display Mode",
                description = "Use 'island' for camera punch-hole Dynamic Island, or 'bottom_center' for bottom pill.",
                type = SettingType.TEXT,
                defaultValue = "island"
            ),
            SettingDefinition(
                key = "showDailyTotal",
                title = "Show Daily Total in Expanded View",
                description = "Displays cumulative time spent in the app today when warning/over limit.",
                type = SettingType.TOGGLE,
                defaultValue = "true"
            )
        ),
        script = DOOMSCROLL_SCRIPT.trimIndent()
    )

    private const val DOOMSCROLL_SCRIPT = """
// Doomscroll Speedometer — Pinned HUD Pill with Live Session Timer & Swipe Counter
var APP_LABELS = {
  "com.twitter.android": "X",
  "com.instagram.android": "IG",
  "com.google.android.youtube": "YouTube",
  "com.zhiliaoapp.musically": "TikTok",
  "com.ss.android.ugc.trill": "TikTok",
  "com.reddit.frontpage": "Reddit",
  "com.facebook.katana": "Facebook",
  "com.instagram.barcelona": "Threads"
};

function fmtDuration(totalSec) {
  var s = Math.max(0, Math.floor(totalSec || 0));
  var hrs = Math.floor(s / 3600);
  var mins = Math.floor((s % 3600) / 60);
  var secs = s % 60;
  if (hrs > 0) {
    return hrs + "h " + mins + "m";
  }
  if (mins > 0) {
    return mins + "m " + (secs < 10 ? "0" : "") + secs + "s";
  }
  return secs + "s";
}

function fmtMinutes(totalSec) {
  var mins = Math.max(1, Math.round((totalSec || 0) / 60));
  if (mins >= 60) {
    var h = Math.floor(mins / 60);
    var m = mins % 60;
    return h + "h " + m + "m";
  }
  return mins + "m";
}

function onScreenUpdate(screen) {
  var sess = screen.session;
  if (!sess) return;

  var dailyMode = Boolean(ext.getSetting("dailyCumulativeMode", true));
  var limitMin = Math.max(1, Number(ext.getSetting("sessionLimitMin", 15)));
  var showAfterSec = Math.max(0, Number(ext.getSetting("showAfterSeconds", 0)));
  var verticalOffsetDp = Number(ext.getSetting("verticalOffsetDp", 0));
  var position = String(ext.getSetting("pillPosition", "island")).trim() || "island";
  var showDaily = Boolean(ext.getSetting("showDailyTotal", true));

  var sessionElapsed = Number(sess.elapsedSeconds || 0);
  var todaySec = Number(sess.todaySeconds || 0);
  var elapsed = dailyMode ? todaySec : sessionElapsed;
  var swipes = dailyMode ? Number(sess.todaySwipes || sess.swipeCount || 0) : Number(sess.swipeCount || 0);

  if (sessionElapsed < showAfterSec) {
    ext.hud.clear();
    return;
  }

  var appName = APP_LABELS[screen.packageName] || "Feed";
  var limitSec = limitMin * 60;
  var ratio = Math.min(1.0, elapsed / limitSec);

  var timeStr = fmtDuration(elapsed);
  var swipeCompact = swipes + " sw";

  var badgeColor = "#000000";
  var accentColor = "#10B981";
  var sublabel = "";

  if (elapsed >= limitSec) {
    badgeColor = "#000000";
    accentColor = "#EF4444";
    var overMin = Math.max(1, Math.floor((elapsed - limitSec) / 60));
    sublabel = showDaily && !dailyMode && todaySec >= 60
      ? appName + " over limit · Take a breather? · Today " + fmtMinutes(todaySec)
      : appName + " +" + overMin + "m over " + limitMin + "m limit · Take a breather?";
  } else if (ratio >= 0.70) {
    badgeColor = "#000000";
    accentColor = "#F59E0B";
    var leftSec = Math.max(1, limitSec - elapsed);
    sublabel = showDaily && !dailyMode && todaySec >= 60
      ? appName + " · " + fmtDuration(leftSec) + " left · Today " + fmtMinutes(todaySec)
      : appName + " · " + fmtDuration(leftSec) + " left before " + limitMin + "m limit";
  }

  ext.hud.showPill({
    leftText: timeStr,
    rightText: swipeCompact,
    label: appName + " · " + timeStr + " · " + swipeCompact,
    sublabel: sublabel,
    badgeColor: badgeColor,
    textColor: "#F8FAFC",
    accentColor: accentColor,
    position: position,
    progress: ratio,
    verticalOffsetDp: verticalOffsetDp
  });
}
"""
}
