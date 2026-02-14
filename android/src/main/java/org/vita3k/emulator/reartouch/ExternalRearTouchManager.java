package org.vita3k.emulator.reartouch;

import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.MotionEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.vita3k.emulator.Emulator;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExternalRearTouchManager {
    private static final String TAG = "RearTouch";
    private static final int MAX_TOUCH_POINTERS = 2;
    private static final int DISPLAY_TYPE_UNKNOWN = 0;
    private static final int DISPLAY_TYPE_BUILT_IN = 1;
    private static final int DISPLAY_TYPE_HDMI = 2;
    private static final int DISPLAY_TYPE_WIFI = 3;
    private static final int DISPLAY_TYPE_OVERLAY = 4;
    private static final int DISPLAY_TYPE_VIRTUAL = 5;
    private static final int[] EMPTY_POINTER_IDS = new int[0];
    private static final float[] EMPTY_TOUCH_VALUES = new float[0];

    private final Emulator activity;
    private final DisplayManager displayManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean featureEnabled;
    private boolean gameRunning;
    private boolean hostResumed;
    private boolean listenerRegistered;
    private int rearTouchDisplayId = Display.INVALID_DISPLAY;
    @Nullable
    private RearTouchPresentation rearTouchPresentation;

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
            Log.i(TAG, "Display added id=" + displayId);
            refresh("display_added");
        }

        @Override
        public void onDisplayRemoved(int displayId) {
            Log.i(TAG, "Display removed id=" + displayId);
            refresh("display_removed");
        }

        @Override
        public void onDisplayChanged(int displayId) {
            Log.i(TAG, "Display changed id=" + displayId);
            refresh("display_changed");
        }
    };

    private final RearTouchInputView.TouchCallback touchCallback = this::handleRearTouchMotionEvent;

    public ExternalRearTouchManager(@NonNull Emulator activity) {
        this.activity = activity;
        this.displayManager = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
    }

    public void onHostResume() {
        hostResumed = true;
        registerDisplayListener();
        refresh("host_resume");
    }

    public void onHostPause() {
        hostResumed = false;
        stopRearTouchSurface("host_pause");
        unregisterDisplayListener();
    }

    public void onHostDestroy() {
        hostResumed = false;
        stopRearTouchSurface("host_destroy");
        unregisterDisplayListener();
    }

    public void setFeatureEnabled(boolean enabled) {
        if (featureEnabled == enabled) {
            return;
        }

        featureEnabled = enabled;
        Log.i(TAG, "Feature toggle changed enabled=" + enabled);
        refresh("feature_toggle");
    }

    public void setGameRunning(boolean running) {
        if (gameRunning == running) {
            return;
        }

        gameRunning = running;
        Log.i(TAG, "Game running state changed running=" + running);
        refresh("game_running_state");
    }

    public void refresh(@NonNull String reason) {
        if (displayManager == null) {
            Log.w(TAG, "DisplayManager unavailable, cannot evaluate rear-touch display.");
            stopRearTouchSurface("display_manager_unavailable");
            return;
        }

        final int mainDisplayId = resolveMainDisplayId();
        final Display targetDisplay = pickRearTouchDisplay(mainDisplayId);
        final boolean shouldRun = featureEnabled && gameRunning && hostResumed && targetDisplay != null;

        Log.i(TAG, "Evaluate reason=" + reason
                + " mainDisplay=" + mainDisplayId
                + " targetDisplay=" + (targetDisplay != null ? targetDisplay.getDisplayId() : Display.INVALID_DISPLAY)
                + " featureEnabled=" + featureEnabled
                + " gameRunning=" + gameRunning
                + " hostResumed=" + hostResumed
                + " implementation=presentation_only");

        if (!shouldRun) {
            stopRearTouchSurface("state_not_satisfied:" + reason);
            return;
        }

        final int targetDisplayId = targetDisplay.getDisplayId();
        if (isRearTouchSurfaceActive() && rearTouchDisplayId == targetDisplayId) {
            return;
        }

        if (isRearTouchSurfaceActive()) {
            stopRearTouchSurface("migrate_display:" + reason);
        }

        startRearTouchSurface(targetDisplay, reason);
    }

    private void registerDisplayListener() {
        if (listenerRegistered || displayManager == null) {
            return;
        }

        displayManager.registerDisplayListener(displayListener, mainHandler);
        listenerRegistered = true;
    }

    private void unregisterDisplayListener() {
        if (!listenerRegistered || displayManager == null) {
            return;
        }

        displayManager.unregisterDisplayListener(displayListener);
        listenerRegistered = false;
    }

    private int resolveMainDisplayId() {
        final Display display = activity.getDisplay();
        if (display != null) {
            return display.getDisplayId();
        }
        return Display.DEFAULT_DISPLAY;
    }

    @Nullable
    private Display pickRearTouchDisplay(int mainDisplayId) {
        final Display[] displays = displayManager.getDisplays();
        if (displays == null || displays.length == 0) {
            return null;
        }

        logDisplayInventory(displays, mainDisplayId);

        Display selected = null;
        long selectedArea = -1;
        for (Display display : displays) {
            if (!isRearTouchDisplayCandidate(display, mainDisplayId)) {
                continue;
            }

            final Point size = getDisplaySize(display);
            final long area = (long) size.x * size.y;
            if (selected == null || area > selectedArea) {
                selected = display;
                selectedArea = area;
            }
        }

        if (selected != null) {
            Log.i(TAG, "Selected rear touch display id=" + selected.getDisplayId() + " name=" + selected.getName());
        } else {
            Log.i(TAG, "No usable rear touch display found.");
        }
        return selected;
    }

    private boolean isRearTouchDisplayCandidate(@NonNull Display display, int mainDisplayId) {
        if (display.getDisplayId() == mainDisplayId) {
            return false;
        }

        if (display.getState() == Display.STATE_OFF) {
            return false;
        }

        final String displayName = display.getName();
        if (displayName != null && displayName.toLowerCase(Locale.ROOT).contains("hidden")) {
            return false;
        }

        final int flags = display.getFlags();
        if ((flags & Display.FLAG_PRIVATE) != 0) {
            return false;
        }

        final int displayType = getDisplayTypeCompat(display);
        return displayType != DISPLAY_TYPE_VIRTUAL;
    }

    private void logDisplayInventory(@NonNull Display[] displays, int mainDisplayId) {
        final List<String> entries = new ArrayList<>(displays.length);
        for (Display display : displays) {
            final Point size = getDisplaySize(display);
            entries.add(
                    "id=" + display.getDisplayId()
                            + " main=" + (display.getDisplayId() == mainDisplayId)
                            + " name=" + display.getName()
                            + " state=" + displayStateToString(display.getState())
                            + " flags=0x" + Integer.toHexString(display.getFlags())
                            + " type=" + displayTypeToString(getDisplayTypeCompat(display))
                            + " size=" + size.x + "x" + size.y
                            + " rotation=" + display.getRotation()
            );
        }
        Log.i(TAG, "Displays: " + entries);
    }

    @NonNull
    private Point getDisplaySize(@NonNull Display display) {
        final Point size = new Point();
        display.getRealSize(size);
        if (size.x > 0 && size.y > 0) {
            return size;
        }

        final Display.Mode mode = display.getMode();
        if (mode != null) {
            size.x = mode.getPhysicalWidth();
            size.y = mode.getPhysicalHeight();
        }
        return size;
    }

    private boolean isRearTouchSurfaceActive() {
        return rearTouchPresentation != null && rearTouchPresentation.isShowing();
    }

    private void startRearTouchSurface(@NonNull Display display, @NonNull String reason) {
        if (startRearTouchPresentation(display, reason)) {
            return;
        }

        Log.w(TAG, "Unable to start rear touch surface using Presentation.");
    }

    private boolean startRearTouchPresentation(@NonNull Display display, @NonNull String reason) {
        try {
            final RearTouchPresentation presentation = new RearTouchPresentation(activity, display, touchCallback);
            presentation.show();

            rearTouchPresentation = presentation;
            rearTouchDisplayId = display.getDisplayId();
            safeSetExternalRearTouchActive(true);
            Log.i(TAG, "Started RearTouchPresentation display=" + rearTouchDisplayId + " reason=" + reason);
            Log.i(TAG, "RearTouch implementation active=Presentation, touch mapping mode=raw_coordinates");
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Failed to start RearTouchPresentation.", e);
            stopRearTouchSurface("presentation_start_failed");
            return false;
        }
    }

    private void stopRearTouchSurface(@NonNull String reason) {
        final boolean hadSurface = rearTouchDisplayId != Display.INVALID_DISPLAY || isRearTouchSurfaceActive();
        if (!hadSurface) {
            safeSetExternalRearTouchActive(false);
            return;
        }

        Log.i(TAG, "Stopping rear touch surface reason=" + reason + " mode=presentation");
        safeSetExternalRearTouchPoints(EMPTY_POINTER_IDS, EMPTY_TOUCH_VALUES, EMPTY_TOUCH_VALUES, 0);
        safeSetExternalRearTouchActive(false);

        if (rearTouchPresentation != null) {
            final RearTouchPresentation presentation = rearTouchPresentation;
            rearTouchPresentation = null;
            try {
                presentation.dismiss();
            } catch (RuntimeException error) {
                Log.w(TAG, "Failed to dismiss RearTouchPresentation.", error);
            }
        }

        rearTouchDisplayId = Display.INVALID_DISPLAY;
    }

    private void handleRearTouchMotionEvent(@NonNull MotionEvent event, int width, int height, int displayRotation) {
        if (rearTouchDisplayId == Display.INVALID_DISPLAY) {
            return;
        }

        final int action = event.getActionMasked();
        final int actionIndex = event.getActionIndex();
        final boolean pointerReleased = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;

        if (action == MotionEvent.ACTION_CANCEL) {
            safeSetExternalRearTouchPoints(EMPTY_POINTER_IDS, EMPTY_TOUCH_VALUES, EMPTY_TOUCH_VALUES, 0);
            return;
        }

        final int pointerCount = event.getPointerCount();
        final int[] pointerIds = new int[Math.min(pointerCount, MAX_TOUCH_POINTERS)];
        final float[] xNorm = new float[pointerIds.length];
        final float[] yNorm = new float[pointerIds.length];

        int outCount = 0;
        final float widthScale = 1.0f / Math.max(1, width);
        final float heightScale = 1.0f / Math.max(1, height);
        for (int i = 0; i < pointerCount && outCount < MAX_TOUCH_POINTERS; i++) {
            if (pointerReleased && i == actionIndex) {
                continue;
            }

            final float normalizedX = clamp01(event.getX(i) * widthScale);
            final float normalizedY = clamp01(event.getY(i) * heightScale);
            pointerIds[outCount] = event.getPointerId(i) & 0x7F;
            xNorm[outCount] = normalizedX;
            yNorm[outCount] = normalizedY;
            outCount++;
        }

        safeSetExternalRearTouchPoints(pointerIds, xNorm, yNorm, outCount);
    }

    private static float clamp01(float value) {
        if (value < 0.0f) {
            return 0.0f;
        }
        if (value > 1.0f) {
            return 1.0f;
        }
        return value;
    }

    @NonNull
    private static String displayStateToString(int state) {
        switch (state) {
            case Display.STATE_OFF:
                return "OFF";
            case Display.STATE_ON:
                return "ON";
            case Display.STATE_DOZE:
                return "DOZE";
            case Display.STATE_DOZE_SUSPEND:
                return "DOZE_SUSPEND";
            case Display.STATE_UNKNOWN:
            default:
                return "UNKNOWN(" + state + ")";
        }
    }

    @NonNull
    private static String displayTypeToString(int type) {
        switch (type) {
            case DISPLAY_TYPE_BUILT_IN:
                return "BUILT_IN";
            case DISPLAY_TYPE_HDMI:
                return "HDMI";
            case DISPLAY_TYPE_WIFI:
                return "WIFI";
            case DISPLAY_TYPE_OVERLAY:
                return "OVERLAY";
            case DISPLAY_TYPE_VIRTUAL:
                return "VIRTUAL";
            case DISPLAY_TYPE_UNKNOWN:
            default:
                return "UNKNOWN(" + type + ")";
        }
    }

    private static int getDisplayTypeCompat(@NonNull Display display) {
        try {
            final Method getTypeMethod = Display.class.getMethod("getType");
            final Object typeValue = getTypeMethod.invoke(display);
            if (typeValue instanceof Integer) {
                return (Integer) typeValue;
            }
        } catch (Exception ignored) {
        }

        final String displayName = display.getName();
        if (displayName != null && displayName.toLowerCase(Locale.ROOT).contains("virtual")) {
            return DISPLAY_TYPE_VIRTUAL;
        }

        return DISPLAY_TYPE_UNKNOWN;
    }

    private void safeSetExternalRearTouchActive(boolean enabled) {
        try {
            activity.setExternalRearTouchActive(enabled);
        } catch (UnsatisfiedLinkError error) {
            Log.w(TAG, "Native method setExternalRearTouchActive unavailable.", error);
        }
    }

    private void safeSetExternalRearTouchPoints(int[] pointerIds, float[] xNorm, float[] yNorm, int count) {
        try {
            activity.setExternalRearTouchPoints(pointerIds, xNorm, yNorm, count);
        } catch (UnsatisfiedLinkError error) {
            Log.w(TAG, "Native method setExternalRearTouchPoints unavailable.", error);
        }
    }
}
