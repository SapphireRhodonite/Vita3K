package org.vita3k.emulator.reartouch;

import android.app.Presentation;
import android.content.Context;
import android.os.Bundle;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

final class RearTouchPresentation extends Presentation {
    private final RearTouchInputView.TouchCallback touchCallback;

    RearTouchPresentation(Context outerContext, Display display, RearTouchInputView.TouchCallback touchCallback) {
        super(outerContext, display);
        this.touchCallback = touchCallback;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyWindowFlags();
        setContentView(new RearTouchInputView(getContext(), touchCallback));
        hideSystemBars();
    }

    private void applyWindowFlags() {
        Window window = getWindow();
        if (window == null) {
            return;
        }

        window.addFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        );
    }

    private void hideSystemBars() {
        Window window = getWindow();
        if (window == null) {
            return;
        }

        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }
}
