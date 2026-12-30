package tw.nekomimi.nekogram;

import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.tgnet.TLObject;

public class ErrorDatabase {

    public static String getMethodName(TLObject method) {
        // Since layer 239 TLMethod exposes its canonical schema name directly.
        // Object.toString() no longer contains a nested Java class name.
        if (method == null) {
            return "unknown RPC";
        }
        String name = method.getName();
        if (name.startsWith("TL_")) {
            return name.substring(3).replace('_', '.');
        }
        return name;
    }

    public static void showErrorToast(TLObject method, String text) {
        if (text.equals("FILE_REFERENCE_EXPIRED")) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> Toast.makeText(ApplicationLoader.applicationContext, getMethodName(method) + ": " + text, Toast.LENGTH_SHORT).show());
    }
}
