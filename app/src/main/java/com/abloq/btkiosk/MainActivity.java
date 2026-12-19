package com.abloq.btkiosk;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * אקטיביטי שקוף וריק. כל תפקידו לפתוח את מסך הבלוטוס של המערכת,
 * ולפתוח אותו מחדש בכל פעם שחוזרים אליו (למשל אחרי כפתור "אחורה").
 * שתי לחיצות "אחורה" ברצף (בתוך 1.5 שניות) סוגרות את האפליקציה.
 * אין כאן שום ציור, נעילה, הצמדה או הרשאות.
 */
public class MainActivity extends Activity {

    private static final long MIN_GAP_MS = 800;        // מרווח מינימלי בין פתיחות
    private static final long RETRY_MS = 2500;         // אם המסך לא נפתח, ננסה שוב
    private static final long DOUBLE_BACK_MS = 1500;   // חלון הזמן לשתי לחיצות אחורה

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean resumed = false;
    private boolean exiting = false;
    private boolean pausedAfterLaunch = false;
    private long lastLaunch = 0;
    private long lastBackEvent = 0;

    private final Runnable launcher = new Runnable() {
        @Override
        public void run() {
            launchBluetoothSettings();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        // חזרה ממסך הבלוטוס (אחרי שהוא נפתח) נחשבת ללחיצה על "אחורה"
        if (pausedAfterLaunch) {
            pausedAfterLaunch = false;
            registerBack();
        }
        if (!exiting) schedule(0);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        if (lastLaunch != 0) pausedAfterLaunch = true;
        handler.removeCallbacks(launcher);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (resumed && !exiting) schedule(0);
    }

    /** לחיצה על "אחורה" כשהמסך השקוף שלנו מוצג. */
    @Override
    public void onBackPressed() {
        registerBack();
        if (!exiting) schedule(0);
    }

    /** שתי לחיצות אחורה בתוך החלון הקצוב סוגרות את האפליקציה. */
    private void registerBack() {
        long now = SystemClock.uptimeMillis();
        if (lastBackEvent != 0 && now - lastBackEvent <= DOUBLE_BACK_MS) {
            exiting = true;
            handler.removeCallbacks(launcher);
            finish();
            return;
        }
        lastBackEvent = now;
    }

    private void schedule(long delayMs) {
        handler.removeCallbacks(launcher);
        long sinceLast = SystemClock.uptimeMillis() - lastLaunch;
        long wait = Math.max(delayMs, MIN_GAP_MS - sinceLast);
        handler.postDelayed(launcher, Math.max(0, wait));
    }

    private void launchBluetoothSettings() {
        if (!resumed || exiting) return;
        lastLaunch = SystemClock.uptimeMillis();
        try {
            Intent i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } catch (Exception ignored) {
            // נכשל: ננסה שוב בהמשך
        }
        // אם המסך לא עלה (אנחנו עדיין בחזית), onPause לא יבטל את זה והניסיון יחזור.
        handler.postDelayed(launcher, RETRY_MS);
    }
}
