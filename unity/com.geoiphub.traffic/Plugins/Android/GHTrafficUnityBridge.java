package com.geoiphub.traffic.unity;

import android.app.Activity;
import android.content.Context;
import android.location.Location;
import android.os.Build;

import com.geoiphub.traffic.Action;
import com.geoiphub.traffic.BlockScreenText;
import com.geoiphub.traffic.CheckResult;
import com.geoiphub.traffic.Decision;
import com.geoiphub.traffic.GeoIPHub;
import com.geoiphub.traffic.GeoIPHubListener;
import com.geoiphub.traffic.GeoIPHubOptions;
import com.geoiphub.traffic.InlineOptions;
import com.geoiphub.traffic.LogLevel;
import com.geoiphub.traffic.MotionOnCheck;
import com.geoiphub.traffic.Module;
import com.geoiphub.traffic.Modules;
import com.geoiphub.traffic.SdkError;
import com.geoiphub.traffic.Subscription;
import com.geoiphub.traffic.Verdict;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class GHTrafficUnityBridge {
    private static final Object LOCK = new Object();
    private static Subscription subscription;
    private static volatile GHTrafficUnityEventCallback eventCallback;

    private GHTrafficUnityBridge() {
    }

    public static void setEventCallback(GHTrafficUnityEventCallback callback) {
        eventCallback = callback;
        try {
            synchronized (LOCK) {
                if (subscription == null) {
                    subscription = GeoIPHub.addListener(new Listener());
                }
            }
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static void setWrapper(String name, String version) {
        try {
            Class<?> internal = Class.forName("com.geoiphub.traffic.GeoIPHubInternal");
            Method method = internal.getMethod("setWrapper", String.class, String.class);
            Object target = null;
            if (!Modifier.isStatic(method.getModifiers())) {
                target = internal.getField("INSTANCE").get(null);
            }
            method.invoke(target, name, version);
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static void start(Context context, String appKey, String optionsJson) {
        try {
            Context app = context.getApplicationContext();
            GeoIPHub.start(app != null ? app : context, appKey, parseOptions(optionsJson));
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static void stop() {
        try {
            GeoIPHub.stop();
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static String decision() {
        try {
            return decisionJson(GeoIPHub.getDecision()).toString();
        } catch (Throwable t) {
            emitFailure(t);
            return null;
        }
    }

    public static String sessionId() {
        try {
            return GeoIPHub.getSessionId();
        } catch (Throwable t) {
            emitFailure(t);
            return null;
        }
    }

    public static void check(String action, String nonce, long timeoutMs, final GHTrafficUnityResultCallback callback) {
        try {
            GeoIPHub.check(action, emptyToNull(nonce), timeoutMs, result -> deliver(callback, checkJson(result)));
        } catch (Throwable t) {
            emitFailure(t);
            deliver(callback, null);
        }
    }

    public static void identify(String accountId) {
        try {
            GeoIPHub.identify(emptyToNull(accountId));
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static void setConsent(boolean granted) {
        try {
            GeoIPHub.setConsent(granted);
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static void setModuleEnabled(String module, boolean enabled) {
        try {
            Module m = moduleFrom(module);
            if (m != null) {
                GeoIPHub.setModuleEnabled(m, enabled);
            }
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static void setLocation(String locationJson) {
        try {
            if (locationJson == null || locationJson.isEmpty()) {
                GeoIPHub.setLocation(null);
                return;
            }
            JSONObject o = new JSONObject(locationJson);
            Location location = new Location("host");
            location.setLatitude(o.getDouble("latitude"));
            location.setLongitude(o.getDouble("longitude"));
            if (o.has("accuracy") && !o.isNull("accuracy")) {
                location.setAccuracy((float) o.getDouble("accuracy"));
            }
            if (o.has("timestampMs") && !o.isNull("timestampMs")) {
                location.setTime(o.getLong("timestampMs"));
            } else {
                location.setTime(System.currentTimeMillis());
            }
            if (o.optBoolean("mock", false) && Build.VERSION.SDK_INT >= 31) {
                location.setMock(true);
            }
            GeoIPHub.setLocation(location);
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    public static String headers(String url, String method) {
        try {
            JSONObject o = new JSONObject();
            Map<String, String> headers = GeoIPHub.headers(url, method);
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    o.put(e.getKey(), e.getValue());
                }
            }
            return o.toString();
        } catch (Throwable t) {
            emitFailure(t);
            return "{}";
        }
    }

    public static void linkToken(final GHTrafficUnityResultCallback callback) {
        try {
            GeoIPHub.linkToken(token -> deliver(callback, token));
        } catch (Throwable t) {
            emitFailure(t);
            deliver(callback, null);
        }
    }

    public static void showBlockScreen(Activity activity) {
        try {
            GeoIPHub.showBlockScreen(activity);
        } catch (Throwable t) {
            emitFailure(t);
        }
    }

    static GeoIPHubOptions parseOptions(String json) {
        JSONObject o;
        try {
            o = json == null || json.isEmpty() ? new JSONObject() : new JSONObject(json);
        } catch (Throwable t) {
            o = new JSONObject();
        }
        com.geoiphub.traffic.Collection collection = "strict".equals(o.optString("collection", "full"))
                ? com.geoiphub.traffic.Collection.STRICT
                : com.geoiphub.traffic.Collection.FULL;
        BlockScreenText blockScreenText = null;
        JSONObject text = o.optJSONObject("blockScreenText");
        if (text != null) {
            blockScreenText = new BlockScreenText(
                    text.optString("title", "Access blocked"),
                    text.optString("message", "Access to this app has been restricted."));
        }
        InlineOptions inline = null;
        JSONObject inlineJson = o.optJSONObject("inline");
        if (inlineJson != null) {
            List<String> hosts = new ArrayList<>();
            JSONArray array = inlineJson.optJSONArray("hosts");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    String host = array.optString(i, null);
                    if (host != null && !array.isNull(i)) {
                        hosts.add(host);
                    }
                }
            }
            inline = new InlineOptions(hosts);
        }
        Long project = null;
        if (o.has("playCloudProjectNumber") && !o.isNull("playCloudProjectNumber")) {
            project = o.optLong("playCloudProjectNumber");
        }
        return new GeoIPHubOptions(
                collection,
                o.optBoolean("consentRequired", false),
                o.optBoolean("childDirected", false),
                o.optBoolean("monitorOnly", false),
                o.optBoolean("blockScreen", false),
                blockScreenText,
                parseModules(o.optJSONObject("modules")),
                inline,
                o.optLong("checkTimeoutMs", 2500L),
                motionOnCheckFrom(o.optString("motionOnCheck", "sensitive")),
                logLevelFrom(o.optString("logLevel", "warn")),
                project,
                nullableString(o, "endpoint"),
                null);
    }

    static Modules parseModules(JSONObject m) {
        JSONObject o = m != null ? m : new JSONObject();
        return new Modules(
                o.optBoolean("scam", true),
                o.optBoolean("input", true),
                o.optBoolean("motion", true),
                o.optBoolean("networkProbes", true),
                o.optBoolean("attestation", true),
                o.optBoolean("touchBehaviour", false),
                o.optBoolean("accessibilitySummary", false),
                o.optBoolean("remoteAccessQuery", false),
                o.optBoolean("hostLocation", false));
    }

    static MotionOnCheck motionOnCheckFrom(String value) {
        switch (value) {
            case "always":
                return MotionOnCheck.ALWAYS;
            case "never":
                return MotionOnCheck.NEVER;
            default:
                return MotionOnCheck.SENSITIVE;
        }
    }

    static LogLevel logLevelFrom(String value) {
        switch (value) {
            case "none":
                return LogLevel.NONE;
            case "error":
                return LogLevel.ERROR;
            case "info":
                return LogLevel.INFO;
            case "debug":
                return LogLevel.DEBUG;
            default:
                return LogLevel.WARN;
        }
    }

    static Module moduleFrom(String value) {
        if (value == null) {
            return null;
        }
        switch (value) {
            case "scam":
                return Module.SCAM;
            case "input":
                return Module.INPUT;
            case "motion":
                return Module.MOTION;
            case "networkProbes":
                return Module.NETWORK_PROBES;
            case "attestation":
                return Module.ATTESTATION;
            case "touchBehaviour":
                return Module.TOUCH_BEHAVIOUR;
            case "accessibilitySummary":
                return Module.ACCESSIBILITY_SUMMARY;
            case "remoteAccessQuery":
                return Module.REMOTE_ACCESS_QUERY;
            case "hostLocation":
                return Module.HOST_LOCATION;
            default:
                return null;
        }
    }

    static String wire(Enum<?> value) {
        return value == null ? null : value.name().toLowerCase(Locale.ROOT);
    }

    static Object orNull(Object value) {
        return value == null ? JSONObject.NULL : value;
    }

    static String nullableString(JSONObject o, String key) {
        if (!o.has(key) || o.isNull(key)) {
            return null;
        }
        return o.optString(key, null);
    }

    static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    static JSONObject errorJson(SdkError error) throws Exception {
        if (error == null) {
            return null;
        }
        JSONObject o = new JSONObject();
        o.put("code", wire(error.getCode()));
        o.put("message", error.getMessage());
        o.put("retryable", error.getRetryable());
        return o;
    }

    static JSONObject decisionJson(Decision d) throws Exception {
        JSONObject o = new JSONObject();
        o.put("state", wire(d.getState()));
        o.put("enforced", d.getEnforced());
        o.put("decided", orNull(wire(d.getDecided())));
        o.put("mode", wire(d.getMode()));
        o.put("verdict", orNull(wire(d.getVerdict())));
        o.put("failOpen", d.getFailOpen());
        o.put("error", orNull(errorJson(d.getError())));
        return o;
    }

    static String checkJson(CheckResult r) {
        try {
            JSONObject o = new JSONObject();
            Action action = r.getAction();
            Action decided = r.getDecided();
            Verdict verdict = r.getVerdict();
            o.put("action", wire(action));
            o.put("decided", orNull(wire(decided)));
            o.put("verdict", orNull(wire(verdict)));
            o.put("mode", wire(r.getMode()));
            o.put("score", orNull(r.getScore()));
            o.put("scamRisk", wire(r.getScamRisk()));
            o.put("agent", r.getAgent());
            JSONArray reasons = new JSONArray();
            if (r.getReasons() != null) {
                for (String reason : r.getReasons()) {
                    reasons.put(reason);
                }
            }
            o.put("reasons", reasons);
            o.put("token", orNull(r.getToken()));
            o.put("tokenExpiresAtMs", orNull(r.getTokenExpiresAtMs()));
            o.put("sessionId", orNull(r.getSessionId()));
            o.put("failOpen", r.getFailOpen());
            o.put("error", orNull(errorJson(r.getError())));
            return o.toString();
        } catch (Throwable t) {
            emitFailure(t);
            return null;
        }
    }

    static void deliver(GHTrafficUnityResultCallback callback, String json) {
        if (callback == null) {
            return;
        }
        try {
            callback.onResult(json);
        } catch (Throwable ignored) {
        }
    }

    static void emit(String name, String json) {
        GHTrafficUnityEventCallback callback = eventCallback;
        if (callback == null || json == null) {
            return;
        }
        try {
            callback.onEvent(name, json);
        } catch (Throwable ignored) {
        }
    }

    static void emitFailure(Throwable t) {
        try {
            JSONObject o = new JSONObject();
            o.put("code", "internal");
            o.put("message", "Unity bridge call failed: " + t.getClass().getSimpleName());
            o.put("retryable", false);
            emit("error", o.toString());
        } catch (Throwable ignored) {
        }
    }

    static final class Listener implements GeoIPHubListener {
        @Override
        public void onSessionStarted(String sessionId) {
            try {
                JSONObject o = new JSONObject();
                o.put("sessionId", sessionId);
                emit("sessionStarted", o.toString());
            } catch (Throwable t) {
                emitFailure(t);
            }
        }

        @Override
        public void onDecision(Decision decision) {
            try {
                emit("decision", decisionJson(decision).toString());
            } catch (Throwable t) {
                emitFailure(t);
            }
        }

        @Override
        public void onBlocked(Decision decision) {
            try {
                emit("blocked", decisionJson(decision).toString());
            } catch (Throwable t) {
                emitFailure(t);
            }
        }

        @Override
        public void onCheckCompleted(CheckResult result) {
            emit("checkCompleted", checkJson(result));
        }

        @Override
        public void onError(SdkError error) {
            try {
                JSONObject o = errorJson(error);
                if (o != null) {
                    emit("error", o.toString());
                }
            } catch (Throwable t) {
                emitFailure(t);
            }
        }
    }
}
