package org.telegram.messenger;

import android.content.SharedPreferences;
import android.os.SystemClock;

import org.telegram.tgnet.ConnectionsManager;

import java.util.Arrays;
import java.util.List;

public class ProxyRotationController implements NotificationCenter.NotificationCenterDelegate {
    private final static ProxyRotationController INSTANCE = new ProxyRotationController();

    public final static int DEFAULT_TIMEOUT_INDEX = 1;
    public final static List<Integer> ROTATION_TIMEOUTS = Arrays.asList(
            5, 10, 15, 30, 60
    );

    static int validTimeoutIndex(int index) {
        return index >= 0 && index < ROTATION_TIMEOUTS.size() ? index : DEFAULT_TIMEOUT_INDEX;
    }

    private boolean canRotate() {
        return SharedConfig.proxyRotationEnabled && SharedConfig.isProxyEnabled() && SharedConfig.proxyList.size() > 1
                && ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState() == ConnectionsManager.ConnectionStateConnectingToProxy;
    }

    private boolean isCurrentlyChecking;
    private final Runnable checkProxyAndSwitchRunnable = () -> {
        if (isCurrentlyChecking || !canRotate()) return;
        isCurrentlyChecking = true;

        int currentAccount = UserConfig.selectedAccount;
        for (int i = 0; i < SharedConfig.proxyList.size(); i++) {
            SharedConfig.ProxyInfo proxyInfo = SharedConfig.proxyList.get(i);
            long elapsed = SystemClock.elapsedRealtime() - proxyInfo.availableCheckTime;
            if (proxyInfo.checking || (proxyInfo.availableCheckTime != 0 && elapsed >= 0 && elapsed < 2 * 60 * 1000)) {
                continue;
            }
            proxyInfo.checking = true;
            ConnectionsManager.getInstance(currentAccount).checkProxy(proxyInfo.settings, time -> AndroidUtilities.runOnUIThread(() -> {
                proxyInfo.availableCheckTime = SystemClock.elapsedRealtime();
                proxyInfo.checking = false;
                if (time == -1) {
                    proxyInfo.available = false;
                    proxyInfo.ping = 0;
                } else {
                    proxyInfo.ping = time;
                    proxyInfo.available = true;
                }
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyCheckDone, proxyInfo);
            }));
        }

        switchToAvailable();
    };

    public static void init() {
        INSTANCE.initInternal();
    }

    private void switchToAvailable() {
        isCurrentlyChecking = false;

        if (!canRotate()) {
            return;
        }

        // A failed check (or a reply from the current proxy) can arrive before
        // the other candidates. Keep listening until a replacement is ready.
        boolean pending = false;
        SharedConfig.ProxyInfo best = null;
        for (SharedConfig.ProxyInfo info : SharedConfig.proxyList) {
            if (info == SharedConfig.currentProxy) continue;
            if (info.checking) {
                pending = true;
                continue;
            }
            if (info.available && info.settings.isValid() && (best == null || info.ping < best.ping)) {
                best = info;
            }
        }
        if (best == null) {
            isCurrentlyChecking = pending;
            return;
        }

        SharedPreferences.Editor editor = MessagesController.getGlobalMainSettings().edit();
        editor.putBoolean("proxy_enabled", true);
        best.settings.toSharedPreferences(editor);
        editor.apply();

        SharedConfig.currentProxy = best;
        ConnectionsManager.setProxySettings(true, best.settings);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyChangedByRotation);
    }

    private void initInternal() {
        for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
            NotificationCenter.getInstance(i).addObserver(this, NotificationCenter.didUpdateConnectionState);
        }
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxyCheckDone);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxySettingsChanged);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.proxyCheckDone) {
            if (!isCurrentlyChecking || args.length == 0 || !(args[0] instanceof SharedConfig.ProxyInfo)
                    || !SharedConfig.proxyList.contains(args[0])) {
                return;
            }

            switchToAvailable();
        } else if (id == NotificationCenter.proxySettingsChanged) {
            isCurrentlyChecking = false;
            AndroidUtilities.cancelRunOnUIThread(checkProxyAndSwitchRunnable);
        } else if (id == NotificationCenter.didUpdateConnectionState && account == UserConfig.selectedAccount) {
            AndroidUtilities.cancelRunOnUIThread(checkProxyAndSwitchRunnable);
            if (!canRotate()) {
                isCurrentlyChecking = false;
            } else if (!isCurrentlyChecking) {
                AndroidUtilities.runOnUIThread(checkProxyAndSwitchRunnable, ROTATION_TIMEOUTS.get(validTimeoutIndex(SharedConfig.proxyRotationTimeout)) * 1000L);
            }
        }
    }
}
