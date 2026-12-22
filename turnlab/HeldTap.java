import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;

// Foreground shell input client for the API 37 test device. No app-side timer
// or MOVE events, and DOWN/UP carry the same gesture start time.
public final class HeldTap {
    public static void main(String[] args) throws Exception {
        Class<?> type = Class.forName("android.hardware.input.InputManagerGlobal");
        Object input = type.getMethod("getInstance").invoke(null);
        Method send = type.getMethod("injectInputEvent", InputEvent.class, int.class);
        int[] holds = {60, 90, 120};
        for (int i = 0; i < 14; i++) {
            long start = SystemClock.uptimeMillis();
            int hold = holds[(i+1)%3];
            for (int action : new int[] { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP }) {
                long when = SystemClock.uptimeMillis();
                MotionEvent event = MotionEvent.obtain(start, when, action, 930f, 1100f, 0);
                event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                // Wait for the injection result, not for UI processing to finish.
                if (!(Boolean) send.invoke(input, event, 1)) throw new IllegalStateException();
                event.recycle();
                if (action == MotionEvent.ACTION_UP && args.length > 0) {
                    SystemClock.sleep(900);
                    Process dump = new ProcessBuilder("dumpsys", "gfxinfo", "lab.turn", "framestats")
                            .redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
                    if (dump.waitFor() != 0) throw new IllegalStateException("gfxinfo failed");
                }
                long deadline = start + (action == MotionEvent.ACTION_DOWN ? hold : 1500);
                SystemClock.sleep(Math.max(0, deadline - SystemClock.uptimeMillis()));
            }
        }
    }
}
