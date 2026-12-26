package im.irin.app;

import androidx.browser.customtabs.CustomTabsCallback;
import com.google.androidbrowserhelper.trusted.LauncherActivity;

/**
 * The browser exclusively owns rendering, authentication, and web storage.
 * Access redirects and temporary offline/network failures should be rendered
 * normally instead of crashing the launcher process. Domain verification is
 * still enforced by the browser; this callback never bypasses it.
 */
public final class IrinActivity extends LauncherActivity {
    @Override
    protected CustomTabsCallback getCustomTabsCallback() {
        return new CustomTabsCallback();
    }
}
