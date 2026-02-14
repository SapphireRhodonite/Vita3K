package org.vita3k.emulator.reartouch;

import android.content.Context;
import android.graphics.Color;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;

final class RearTouchInputView extends View {
    interface TouchCallback {
        void onRearTouchMotionEvent(MotionEvent event, int width, int height, int displayRotation);
    }

    private final TouchCallback callback;

    RearTouchInputView(Context context, TouchCallback callback) {
        super(context);
        this.callback = callback;
        setBackgroundColor(Color.BLACK);
        setClickable(true);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (callback != null) {
            final int width = Math.max(1, getWidth());
            final int height = Math.max(1, getHeight());
            final Display display = getDisplay();
            final int rotation = display != null ? display.getRotation() : 0;
            callback.onRearTouchMotionEvent(event, width, height, rotation);
        }
        return true;
    }
}
