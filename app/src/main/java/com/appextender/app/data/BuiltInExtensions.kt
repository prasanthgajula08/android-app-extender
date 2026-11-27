package com.appextender.app.data

import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.SettingDefinition
import com.appextender.app.model.SettingType

object BuiltInExtensions {

    const val X_AI_SLOP_ID = "x-ai-slop-tagger"
    const val DOOMSCROLL_ID = "doomscroll-speedometer"
    const val LINKEDIN_SLOP_ID = "linkedin-ai-slop-tagger"
    const val UNIVERSAL_KEYWORD_ID = "universal-keyword-tagger"

    val catalog: List<ExtensionManifest> = listOf(
        doomscrollSpeedometer(),
        xAiSlopTagger(),
        linkedInAiSlopTagger(),
        universalKeywordTagger()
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

    fun xAiSlopTagger(): ExtensionManifest = ExtensionManifest(
        id = X_AI_SLOP_ID,
        name = "X AI Slop Tagger",
        version = "1.0.2",
        author = "AppExtender",
        description = "Scans visible posts on your X (Twitter) feed using on-device heuristics (LLM clichés, 'not just X, it's Y' templates, em-dash overuse, engagement-bait hooks, and thread-bro listicles) and tags AI slop so you can scroll right past it.",
        category = "Social",
        accentColorHex = "#EF4444",
        targetPackages = listOf("com.twitter.android"),
        permissions = listOf("ui.read", "overlay.draw", "storage"),
        settingsSchema = listOf(
            SettingDefinition(
                key = "threshold",
                title = "Slop Score Threshold",
                description = "Minimum heuristic score (0-100) required to tag a post. Lower = stricter.",
                type = SettingType.SLIDER,
                defaultValue = "48",
                min = 25f,
                max = 85f,
                step = 1f
            ),
            SettingDefinition(
                key = "dimOpacity",
                title = "Post Dim Strength (%)",
                description = "Dims tagged AI slop posts so your eyes glide straight past them.",
                type = SettingType.SLIDER,
                defaultValue = "38",
                min = 0f,
                max = 75f,
                step = 1f
            ),
            SettingDefinition(
                key = "showReasons",
                title = "Show Matched Signals",
                description = "Display the top heuristic reasons under the AI Slop pill.",
                type = SettingType.TOGGLE,
                defaultValue = "true"
            ),
            SettingDefinition(
                key = "debugAllPosts",
                title = "Debug: Score All Detected Posts",
                description = "Draws a subtle blue score badge on every post X exposes, helpful for tuning.",
                type = SettingType.TOGGLE,
                defaultValue = "false"
            )
        ),
        script = X_AI_SLOP_SCRIPT.trimIndent()
    )

    fun linkedInAiSlopTagger(): ExtensionManifest = ExtensionManifest(
        id = LINKEDIN_SLOP_ID,
        name = "LinkedIn Slop & Broetry Tagger",
        version = "1.0.0",
        author = "AppExtender",
        description = "Tags AI-generated hustle posts, staccato broetry paragraphs, and 'Agree?' engagement bait on your LinkedIn feed.",
        category = "Social",
        accentColorHex = "#F59E0B",
        targetPackages = listOf("com.linkedin.android"),
        permissions = listOf("ui.read", "overlay.draw", "storage"),
        settingsSchema = listOf(
            SettingDefinition(
                key = "threshold",
                title = "Slop Score Threshold",
                description = "Minimum score (0-100) required to tag a LinkedIn post.",
                type = SettingType.SLIDER,
                defaultValue = "45",
                min = 25f,
                max = 85f,
                step = 1f
            ),
            SettingDefinition(
                key = "dimOpacity",
                title = "Post Dim Strength (%)",
                description = "Dims tagged posts on your feed.",
                type = SettingType.SLIDER,
                defaultValue = "32",
                min = 0f,
                max = 75f,
                step = 1f
            )
        ),
        script = LINKEDIN_SLOP_SCRIPT.trimIndent()
    )

    fun universalKeywordTagger(): ExtensionManifest = ExtensionManifest(
        id = UNIVERSAL_KEYWORD_ID,
        name = "Universal Keyword Tagger",
        version = "1.0.0",
        author = "AppExtender",
        description = "Works across any Android app. Enter comma-separated keywords (e.g. spoilers, crypto, promo) and matching cards are tagged automatically.",
        category = "Utilities",
        accentColorHex = "#8B5CF6",
        targetPackages = listOf("*"),
        permissions = listOf("ui.read", "overlay.draw", "storage"),
        settingsSchema = listOf(
            SettingDefinition(
                key = "keywords",
                title = "Watched Keywords (comma-separated)",
                description = "Any visible UI block containing one of these phrases will be tagged.",
                type = SettingType.TEXT,
                defaultValue = "sponsored, promoted, limited time offer, drop a comment"
            ),
            SettingDefinition(
                key = "badgeLabel",
                title = "Badge Label",
                description = "Label displayed on matched cards.",
                type = SettingType.TEXT,
                defaultValue = "Keyword Match"
            ),
            SettingDefinition(
                key = "dimOpacity",
                title = "Card Dim Strength (%)",
                description = "Optional translucent veil over matched cards.",
                type = SettingType.SLIDER,
                defaultValue = "22",
                min = 0f,
                max = 75f,
                step = 1f
            )
        ),
        script = UNIVERSAL_KEYWORD_SCRIPT.trimIndent()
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

    private const val X_AI_SLOP_SCRIPT = """
// X AI Slop Tagger — On-device Multi-Signal Heuristic Extension
var AI_CLICHES = [
  "delve", "tapestry", "testament to", "paradigm shift", "game-changer",
  "game changer", "double-edged sword", "navigating the", "navigate the complexities",
  "in today's fast-paced", "in an era of", "realm of", "landscape of",
  "unlock the power", "unleash the", "elevate your", "revolutionize",
  "pivotal moment", "seamlessly", "foster a", "underscore the", "crucial role",
  "it's worth noting", "it is important to note", "in conclusion",
  "furthermore", "moreover", "resonate deeply", "quietly reshaping",
  "let's break it down", "here's the breakdown", "let's unpack",
  "silent killer", "cheat code", "unfair advantage", "changed my life",
  "synergy", "holistic approach", "actionable insights", "key takeaways"
];

var HOOK_BAIT = [
  "most people don't realize", "most people miss", "nobody is talking about",
  "no one is talking about", "stop scrolling", "read that again",
  "let that sink in", "this changes everything", "you're doing it wrong",
  "the truth nobody tells you", "99% of people", "95% of people",
  "unpopular opinion:", "hot take:", "here's why:", "here's how:",
  "here's the truth", "here's what nobody", "a thread", "thread below"
];

var CTA_BAIT = [
  "bookmark this", "save this for later", "repost if you agree",
  "rt if you agree", "follow me for more", "follow for more",
  "drop a ", "i'll dm you", "comment \"", "reply \"",
  "agree or disagree", "which one are you", "like & repost", "like and repost"
];

var HUMAN_SLANG = [
  "lmao", "lmfao", "lol", "tbh", "ngl", "idk", "bruh", "wtf", "haha",
  "hahaha", "gonna", "wanna", "kinda", "smh", "imo", "rn"
];

var CHROME_NOISE_RE = /^(\d+(\.\d+)?[KMB]?|\d+[smhd]|Reply|Repost|Like|Bookmark|Share|Views?|Grok|More|Follow|Following|For you|Home|Search|Explore|Post|Ad|Promoted)$/i;

function scoreSlop(rawText) {
  var text = (rawText || "").trim();
  if (text.length < 45) {
    return { score: 0, reasons: [] };
  }

  var lower = text.toLowerCase();
  var score = 0;
  var reasons = [];

  // 1. Signature LLM contrastive framing: "It's not just X, it's Y"
  var contrastiveRe = /(it['’]?s|this isn['’]?t|that['’]?s|is) not (just|merely|only|about) [^.!\n]{3,70}[.,;—–\-:]\s*(it['’]?s|this is|that['’]?s|but) /i;
  var lessMoreRe = /\bless about [^.!\n]{3,45},\s*more about\b/i;
  if (contrastiveRe.test(text) || lessMoreRe.test(text)) {
    score += 28;
    reasons.push("Not-just-X framing");
  }

  // 2. Classic LLM cliché vocabulary
  var clicheHits = 0;
  for (var i = 0; i < AI_CLICHES.length; i++) {
    if (lower.indexOf(AI_CLICHES[i]) !== -1) {
      clicheHits++;
    }
  }
  if (clicheHits > 0) {
    score += Math.min(36, clicheHits * 11);
    reasons.push(clicheHits === 1 ? "AI cliché" : clicheHits + " AI clichés");
  }

  // 3. Engagement-bait / thread-bro hooks
  var hookHits = 0;
  for (var h = 0; h < HOOK_BAIT.length; h++) {
    if (lower.indexOf(HOOK_BAIT[h]) !== -1) {
      hookHits++;
    }
  }
  if (hookHits > 0) {
    score += Math.min(34, hookHits * 18);
    reasons.push("Hook bait");
  }

  // 4. Growth-hacking CTA closers
  var ctaHits = 0;
  for (var c = 0; c < CTA_BAIT.length; c++) {
    if (lower.indexOf(CTA_BAIT[c]) !== -1) {
      ctaHits++;
    }
  }
  if (ctaHits > 0) {
    score += Math.min(26, ctaHits * 18);
    reasons.push("CTA bait");
  }

  // 5. Em-dash overuse (— or --)
  var emDashes = (text.match(/—|--/g) || []).length;
  if (emDashes >= 3) {
    score += 24;
    reasons.push(emDashes + " em-dashes");
  } else if (emDashes === 2) {
    score += 15;
    reasons.push("Em-dash pattern");
  }

  // 6. Line-level structural tells (emoji bullets, colon listicles, staccato broetry)
  var lines = text.split(/\n+/).map(function(l) { return l.trim(); }).filter(function(l) { return l.length > 0; });
  var emojiBulletLines = 0;
  var colonListLines = 0;
  var numberedLines = 0;
  var shortDeclarativeLines = 0;

  for (var li = 0; li < lines.length; li++) {
    var line = lines[li];
    if (/^(🚀|🔥|💡|✅|👉|📌|⚡|🎯|🧠|💰|📈|🧵|👇|✨|⚠️|1️⃣|2️⃣|3️⃣|•|→|- )/.test(line)) {
      emojiBulletLines++;
    }
    if (/^(\d+[\.\)]\s*)?[A-Za-z][A-Za-z0-9 &\/\-]{1,26}:\s+.{8,}/.test(line)) {
      colonListLines++;
    }
    if (/^\d+[\.\)\/]\s+/.test(line)) {
      numberedLines++;
    }
    if (line.length >= 12 && line.length <= 72 && /[.!?]$/.test(line)) {
      shortDeclarativeLines++;
    }
  }

  if (emojiBulletLines >= 3) {
    score += 20;
    reasons.push("Emoji listicle");
  } else if (emojiBulletLines === 2 && text.indexOf("🧵") !== -1) {
    score += 14;
    reasons.push("Thread bait");
  }

  if (colonListLines >= 3) {
    score += 18;
    reasons.push("AI colon list");
  }

  if (numberedLines >= 3) {
    score += 14;
    reasons.push("Numbered listicle");
  }

  if (lines.length >= 5 && shortDeclarativeLines >= 4 && (shortDeclarativeLines / lines.length) >= 0.65) {
    score += 15;
    reasons.push("Staccato cadence");
  }

  // 7. Thread / finger-down emoji combos
  if ((text.indexOf("🧵") !== -1 || text.indexOf("👇") !== -1) && (hookHits > 0 || numberedLines >= 2 || lines.length >= 3)) {
    score += 12;
    if (reasons.indexOf("Thread bait") === -1) reasons.push("Thread bait");
  }

  // 8. Human / casual dampeners to minimize false positives
  var slangHits = 0;
  for (var si = 0; si < HUMAN_SLANG.length; si++) {
    var re = new RegExp("\\b" + HUMAN_SLANG[si] + "\\b", "i");
    if (re.test(lower)) slangHits++;
  }
  if (slangHits > 0 && clicheHits === 0) {
    score -= Math.min(18, slangHits * 10);
  }

  // All-lowercase short casual post without strong AI patterns
  if (text === lower && text.length < 180 && clicheHits === 0 && hookHits === 0) {
    score -= 12;
  }

  score = Math.max(0, Math.min(100, Math.round(score)));
  return { score: score, reasons: reasons.slice(0, 2) };
}

function cleanTalkBackPostText(raw) {
  if (!raw) return "";
  var s = raw.replace(/\b\d+(\.\d+)?[KMB]?\s+(replies|reply|reposts?|retweets?|likes?|bookmarks?|views?)\b[.,\s]*/gi, " ");
  s = s.replace(/\bVerified account\b[.,\s]*/gi, " ");
  return s.replace(/\s{2,}/g, " ").trim();
}

function area(b) {
  return Math.max(0, b.right - b.left) * Math.max(0, b.bottom - b.top);
}

function overlapRatio(a, b) {
  var ix = Math.max(0, Math.min(a.right, b.right) - Math.max(a.left, b.left));
  var iy = Math.max(0, Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top));
  var inter = ix * iy;
  var minArea = Math.min(area(a), area(b));
  return minArea > 0 ? inter / minArea : 0;
}

function extractPosts(screen) {
  var nodes = screen.nodes || [];
  var sw = screen.screenWidth || 1080;
  var sh = screen.screenHeight || 2400;
  var topSafe = Math.round(sh * 0.05);
  var bottomSafe = Math.round(sh * 0.96);

  var childrenByParent = {};
  for (var i = 0; i < nodes.length; i++) {
    var nodeItem = nodes[i];
    var pid = nodeItem.parentId;
    if (!childrenByParent[pid]) childrenByParent[pid] = [];
    childrenByParent[pid].push(nodeItem);
  }

  function collectSubtreeText(rootNode) {
    var parts = [];
    var seen = {};
    var stack = [rootNode];
    var visited = 0;
    while (stack.length > 0 && visited < 45) {
      var cur = stack.pop();
      visited++;
      var vid = (cur.viewId || "").toLowerCase();
      if (vid.indexOf("tweet_text") !== -1 || vid.indexOf("tweet_content") !== -1) {
        var direct = (cur.text || cur.contentDescription || "").trim();
        if (direct.length >= 20) return direct;
      }
      var t = (cur.text || "").trim();
      var cd = (cur.contentDescription || "").trim();
      if (t.length >= 4 && !CHROME_NOISE_RE.test(t) && !seen[t]) {
        seen[t] = true;
        parts.push(t);
      } else if (cd.length >= 30 && !seen[cd]) {
        seen[cd] = true;
        parts.push(cleanTalkBackPostText(cd));
      }
      var kids = childrenByParent[cur.id];
      if (kids) {
        for (var k = kids.length - 1; k >= 0; k--) {
          stack.push(kids[k]);
        }
      }
    }
    return parts.join("\n").trim();
  }

  var candidates = [];
  for (var idx = 0; idx < nodes.length; idx++) {
    var n = nodes[idx];
    var b = n.bounds;
    if (!b) continue;
    var w = b.right - b.left;
    var h = b.bottom - b.top;

    if (w < sw * 0.68 || h < 110 || h > sh * 0.88) continue;
    if (b.bottom <= topSafe || b.top >= bottomSafe) continue;

    var vid = (n.viewId || "").toLowerCase();
    var isLikelyRow =
      vid.indexOf("row") !== -1 ||
      vid.indexOf("tweet") !== -1 ||
      vid.indexOf("post") !== -1 ||
      n.isClickable ||
      (n.contentDescription && n.contentDescription.length >= 45);

    if (!isLikelyRow) continue;

    var body = "";
    if (n.text && n.text.length >= 45) {
      body = n.text.trim();
    } else if (n.contentDescription && n.contentDescription.length >= 45) {
      body = cleanTalkBackPostText(n.contentDescription);
    } else {
      body = collectSubtreeText(n);
    }

    if (body.length < 45) continue;

    candidates.push({
      bounds: b,
      text: body,
      area: w * h
    });
  }

  candidates.sort(function(a, b) { return a.area - b.area; });
  var kept = [];
  for (var ci = 0; ci < candidates.length; ci++) {
    var cand = candidates[ci];
    var overlaps = false;
    for (var kj = 0; kj < kept.length; kj++) {
      if (overlapRatio(cand.bounds, kept[kj].bounds) > 0.55) {
        overlaps = true;
        break;
      }
    }
    if (!overlaps) {
      kept.push(cand);
    }
  }
  return kept;
}

function onScreenUpdate(screen) {
  var threshold = Number(ext.getSetting("threshold", 48));
  var dimPct = Number(ext.getSetting("dimOpacity", 38));
  var showReasons = Boolean(ext.getSetting("showReasons", true));
  var debugAll = Boolean(ext.getSetting("debugAllPosts", false));

  var posts = extractPosts(screen);
  var flaggedCount = 0;

  for (var i = 0; i < posts.length; i++) {
    var post = posts[i];
    var cacheKey = "v1_" + ext.hash(post.text);
    var cached = ext.storage.get(cacheKey);
    var result;
    if (cached) {
      result = JSON.parse(cached);
    } else {
      result = scoreSlop(post.text);
      ext.storage.set(cacheKey, JSON.stringify(result));
    }

    if (result.score >= threshold) {
      flaggedCount++;
      var severityColor = result.score >= 72 ? "#DC2626" : "#EA580C";
      var label = result.score >= 72
        ? "AI Slop · " + result.score + "%"
        : "Likely AI · " + result.score + "%";
      var sub = showReasons && result.reasons.length > 0
        ? result.reasons.join(" · ")
        : "";

      ext.overlay.drawTag(post.bounds, {
        label: label,
        sublabel: sub,
        badgeColor: severityColor,
        borderColor: severityColor,
        textColor: "#FFFFFF",
        dimOpacity: dimPct / 100.0,
        badgePosition: "top_right"
      });
    } else if (debugAll) {
      ext.overlay.drawTag(post.bounds, {
        label: "Human · " + result.score + "%",
        sublabel: result.reasons.join(" · "),
        badgeColor: "#0284C7",
        borderColor: "#38BDF8",
        textColor: "#FFFFFF",
        dimOpacity: 0.0,
        badgePosition: "top_right"
      });
    }
  }

  if (posts.length > 0 && flaggedCount > 0) {
    ext.log("Scanned " + posts.length + " posts, tagged " + flaggedCount + " AI slop");
  }
}
"""

    private const val LINKEDIN_SLOP_SCRIPT = """
// LinkedIn AI Slop & Broetry Tagger
var SIGNALS = [
  { re: /agree\?/i, pts: 24, name: "Agree? bait" },
  { re: /thoughts\?/i, pts: 18, name: "Thoughts? bait" },
  { re: /i['’]?m humbled|thrilled to announce|excited to share/i, pts: 20, name: "Humblebrag cliché" },
  { re: /it['’]?s not (just|about) [^.!\n]{3,60}[.,;—\-]\s*it['’]?s/i, pts: 28, name: "Not-just-X framing" },
  { re: /\b(delve|tapestry|game-changer|paradigm shift|synergy|pivotal|seamlessly|elevate)\b/i, pts: 16, name: "LLM buzzword" },
  { re: /repost to help|comment .* below|follow me for more/i, pts: 22, name: "CTA bait" },
  { re: /what .* taught me about b2b/i, pts: 35, name: "B2B satire/slop" }
];

function onScreenUpdate(screen) {
  var threshold = Number(ext.getSetting("threshold", 45));
  var dimPct = Number(ext.getSetting("dimOpacity", 32));
  var sw = screen.screenWidth || 1080;
  var sh = screen.screenHeight || 2400;
  var nodes = screen.nodes || [];

  for (var i = 0; i < nodes.length; i++) {
    var n = nodes[i];
    var text = (n.text || n.contentDescription || "").trim();
    if (text.length < 60) continue;
    var b = n.bounds;
    if (!b || (b.right - b.left) < sw * 0.65 || (b.bottom - b.top) < 100 || (b.bottom - b.top) > sh * 0.85) continue;

    var score = 0;
    var reasons = [];
    for (var s = 0; s < SIGNALS.length; s++) {
      if (SIGNALS[s].re.test(text)) {
        score += SIGNALS[s].pts;
        reasons.push(SIGNALS[s].name);
      }
    }

    var lines = text.split(/\n+/).map(function(l) { return l.trim(); }).filter(function(l) { return l.length > 0; });
    if (lines.length >= 6) {
      score += 18;
      reasons.push("Broetry spacing");
    }
    var emDashes = (text.match(/—/g) || []).length;
    if (emDashes >= 2) {
      score += 16;
      reasons.push("Em-dashes");
    }

    if (score >= threshold) {
      ext.overlay.drawTag(b, {
        label: "LinkedIn Slop · " + Math.min(100, score) + "%",
        sublabel: reasons.slice(0, 2).join(" · "),
        badgeColor: "#D97706",
        borderColor: "#F59E0B",
        textColor: "#FFFFFF",
        dimOpacity: dimPct / 100.0,
        badgePosition: "top_right"
      });
    }
  }
}
"""

    private const val UNIVERSAL_KEYWORD_SCRIPT = """
// Universal Keyword Tagger — Works in any Android app
function onScreenUpdate(screen) {
  var rawKeywords = String(ext.getSetting("keywords", "sponsored, promoted"));
  var badgeLabel = String(ext.getSetting("badgeLabel", "Keyword Match")) || "Keyword Match";
  var dimPct = Number(ext.getSetting("dimOpacity", 22));

  var keywords = rawKeywords
    .split(",")
    .map(function(k) { return k.trim().toLowerCase(); })
    .filter(function(k) { return k.length >= 2; });

  if (keywords.length === 0) return;

  var nodes = screen.nodes || [];
  var sw = screen.screenWidth || 1080;
  var sh = screen.screenHeight || 2400;

  for (var i = 0; i < nodes.length; i++) {
    var n = nodes[i];
    var b = n.bounds;
    if (!b || (b.right - b.left) < sw * 0.3 || (b.bottom - b.top) < 40 || (b.bottom - b.top) > sh * 0.8) continue;

    var hay = ((n.text || "") + " " + (n.contentDescription || "")).toLowerCase();
    if (hay.length < 3) continue;

    for (var k = 0; k < keywords.length; k++) {
      if (hay.indexOf(keywords[k]) !== -1) {
        ext.overlay.drawTag(b, {
          label: badgeLabel,
          sublabel: "Matched: \"" + keywords[k] + "\"",
          badgeColor: "#7C3AED",
          borderColor: "#8B5CF6",
          textColor: "#FFFFFF",
          dimOpacity: dimPct / 100.0,
          badgePosition: "top_right"
        });
        break;
      }
    }
  }
}
"""
}
