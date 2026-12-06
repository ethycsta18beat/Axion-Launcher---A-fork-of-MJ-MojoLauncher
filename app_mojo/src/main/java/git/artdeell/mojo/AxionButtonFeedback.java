package git.artdeell.mojo;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ToggleButton;

/**
 * Applies the launcher-wide button click sound without replacing click listeners.
 * The touch listener observes events and returns false so normal button behavior stays intact.
 */
public final class AxionButtonFeedback {
    private static SoundPool soundPool;
    private static int clickSoundId;
    private static volatile boolean soundLoaded;

    private AxionButtonFeedback() {
    }

    public static synchronized void initialize(Application application) {
        if (soundPool != null) {
            return;
        }

        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        soundPool = new SoundPool.Builder()
                .setMaxStreams(1)
                .setAudioAttributes(attributes)
                .build();

        soundPool.setOnLoadCompleteListener((pool, sampleId, status) -> {
            if (status == 0 && sampleId == clickSoundId) {
                soundLoaded = true;
            }
        });
        clickSoundId = soundPool.load(application.getApplicationContext(), R.raw.minecraft_click, 1);

        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
                if (activity.getWindow() != null) {
                    install(activity.getWindow().getDecorView());
                }
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    public static void install(Dialog dialog) {
        if (dialog == null) {
            return;
        }
        Window window = dialog.getWindow();
        if (window != null) {
            install(window.getDecorView());
        }
    }

    private static void install(View root) {
        if (root == null || Boolean.TRUE.equals(root.getTag(R.id.axion_feedback_root))) {
            return;
        }

        root.setTag(R.id.axion_feedback_root, Boolean.TRUE);
        hookButtons(root);

        ViewTreeObserver observer = root.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.addOnGlobalLayoutListener(() -> hookButtons(root));
        }
    }

    private static void hookButtons(View view) {
        if ((view instanceof Button || view instanceof ImageButton || view instanceof ToggleButton)
                && !Boolean.TRUE.equals(view.getTag(R.id.axion_feedback_button))) {
            // Keep every standard, image, toggle, and custom Button on the same Axion skin.
            // This also replaces per-layout backgrounds that would otherwise bypass the theme.
            view.setBackgroundResource(R.drawable.axion_button_flat);
            view.setSoundEffectsEnabled(false);
            view.setOnTouchListener(new ButtonTouchListener());
            view.setTag(R.id.axion_feedback_button, Boolean.TRUE);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                hookButtons(group.getChildAt(i));
            }
        }
    }

    private static void playClick() {
        SoundPool pool = soundPool;
        int soundId = clickSoundId;
        if (pool != null && soundLoaded && soundId != 0) {
            pool.play(soundId, 1.0f, 1.0f, 1, 0, 1.0f);
        }
    }

    private static final class ButtonTouchListener implements View.OnTouchListener {
        private boolean pressed;

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = view.isEnabled() && view.isClickable();
                    break;
                case MotionEvent.ACTION_UP:
                    boolean inside = event.getX() >= 0 && event.getX() <= view.getWidth()
                            && event.getY() >= 0 && event.getY() <= view.getHeight();
                    if (pressed && view.isEnabled() && view.isPressed() && inside) {
                        playClick();
                    }
                    pressed = false;
                    break;
                case MotionEvent.ACTION_CANCEL:
                    pressed = false;
                    break;
                default:
                    break;
            }
            return false;
        }
    }
}
