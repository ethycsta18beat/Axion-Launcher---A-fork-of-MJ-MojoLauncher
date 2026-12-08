package git.artdeell.mojo;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;

import java.util.List;

/**
 * Adds Axion's Minecraft-style click sound to clickable launcher controls.
 *
 * This deliberately runs only in the launcher process. GameActivity runs in
 * the separate :game process, so Minecraft's own controls never receive this
 * feedback hook.
 */
public final class AxionButtonFeedback {
    private static SoundPool soundPool;
    private static volatile int clickSoundId;
    private static volatile boolean soundLoaded;
    private static Application app;
    private static boolean launcherProcess;

    private AxionButtonFeedback() {
    }

    public static synchronized void initialize(Application application) {
        if (soundPool != null) {
            return;
        }

        app = application;
        launcherProcess = isLauncherProcess(application);
        if (!launcherProcess) {
            return;
        }

        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        soundPool = new SoundPool.Builder()
                .setMaxStreams(3)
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
                if (activity.getWindow() != null && !isGameActivity(activity)) {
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

    private static boolean isLauncherProcess(Application application) {
        String processName = getCurrentProcessName(application);
        return processName != null
                && (processName.equals(application.getPackageName() + ":launcher")
                || processName.equals(application.getPackageName()));
    }

    private static String getCurrentProcessName(Application application) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName();
        }

        ActivityManager manager = (ActivityManager) application.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            return null;
        }
        List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null) {
            return null;
        }
        int pid = Process.myPid();
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (process.pid == pid) {
                return process.processName;
            }
        }
        return null;
    }

    private static boolean isGameActivity(Activity activity) {
        return activity.getClass().getName().equals("git.artdeell.mojo.game.GameActivity");
    }

    /**
     * Also available for dialogs that explicitly register their window.
     */
    public static void install(Dialog dialog) {
        if (!launcherProcess || dialog == null) {
            return;
        }
        Window window = dialog.getWindow();
        if (window != null) {
            install(window.getDecorView());
        }
    }

    private static void install(View root) {
        if (!launcherProcess || root == null
                || Boolean.TRUE.equals(root.getTag(R.id.axion_feedback_root))) {
            return;
        }

        root.setTag(R.id.axion_feedback_root, Boolean.TRUE);
        hookClickableViews(root);

        ViewTreeObserver observer = root.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.addOnGlobalLayoutListener(() -> hookClickableViews(root));
        }
    }

    private static void hookClickableViews(View view) {
        // Covers standard buttons, image buttons, toggles, and custom clickable
        // launcher controls without replacing their existing click listeners.
        if (view.isClickable()
                && !Boolean.TRUE.equals(view.getTag(R.id.axion_feedback_button))) {
            view.setSoundEffectsEnabled(false);
            view.setOnTouchListener(new ButtonTouchListener());
            view.setTag(R.id.axion_feedback_button, Boolean.TRUE);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                hookClickableViews(group.getChildAt(i));
            }
        }
    }

    private static boolean isGameRunningInForeground() {
        Application application = app;
        if (application == null) {
            return false;
        }

        ActivityManager manager = (ActivityManager) application.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }

        List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null) {
            return false;
        }

        String gameProcessName = application.getPackageName() + ":game";
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (gameProcessName.equals(process.processName)
                    && process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) {
                return true;
            }
        }
        return false;
    }

    private static void playClick() {
        SoundPool pool = soundPool;
        int soundId = clickSoundId;
        if (launcherProcess && !isGameRunningInForeground()
                && pool != null && soundLoaded && soundId != 0) {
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
            // Let Android deliver the original click normally.
            return false;
        }
    }
}
