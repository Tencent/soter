package com.tencent.soter.core.sotercore;

import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;

import com.tencent.soter.core.model.ConstantsSoter;
import com.tencent.soter.core.model.SLogger;
import com.tencent.soter.core.model.SReporter;
import com.tencent.soter.soterserver.ISoterService;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Provides timeout-protected synchronous access to SoterService.
 */
final class SoterServiceAdapter implements ConstantsSoter {
    private static final String TAG = "Soter.SoterServiceAdapter";

    private static final long TIMEOUT_REPORT_MAX_WAIT_SECONDS = 10L;
    private static final long TIMEOUT_REPORT_MAX_WAIT_MILLIS = TIMEOUT_REPORT_MAX_WAIT_SECONDS * 1000L;

    private final SoterServiceCallExecutor serviceCallExecutor = new SoterServiceCallExecutor();
    private final Handler timeoutReportHandler = new Handler(Looper.getMainLooper());
    private volatile ISoterService soterService;

    void setSoterService(ISoterService soterService) {
        this.soterService = soterService;
    }

    boolean hasAuthKey(int uid, String authKeyName) {
        if (isCloseSoterServiceAdapter()) {
            return hasAuthKeyDirectly(uid, authKeyName);
        }

        final int soterUid = uid;
        final String keyName = authKeyName;
        Boolean callResult = callSoterService("hasAuthKey", Boolean.FALSE,
                new SoterServiceOperation<Boolean>() {
                    @Override
                    public Boolean call(ISoterService soterService) throws Exception {
                        SLogger.i(TAG, "soter: hasAuthKey service call begin");
                        Boolean result = null;
                        try {
                            result = soterService.hasAuthKey(soterUid, keyName);
                            return result;
                        } finally {
                            SLogger.i(TAG, "soter: hasAuthKey service call end, result: %s", result);
                        }
                    }
                });
        return Boolean.TRUE.equals(callResult);
    }

    private boolean isCloseSoterServiceAdapter() {
        //return SReporter.getExptValue("clicfg_close_soterservice_adapter_android", false);
        return true; // 固化开关，有许多用户的hasAuthKey会超过 2 秒，如果启用异步会导致指纹功能不稳定，因此保持关闭
    }

    private boolean hasAuthKeyDirectly(int uid, String authKeyName) {
        ISoterService currentSoterService = soterService;
        if (currentSoterService == null) {
            SLogger.w(TAG, "soter: hasAuthKey skipped because SoterService is null");
            return false;
        }

        try {
            boolean result = currentSoterService.hasAuthKey(uid, authKeyName);
            SLogger.i(TAG, "soter: hasAuthKey direct call is %s", result);
            return result;
        } catch (Exception e) {
            SLogger.printErrStackTrace(TAG, e, "soter: hasAuthKey direct call fail: ");
            SReporter.reportError(ERR_ANDROID_AIDL_EXCEPTION, "SoterService aidl: hasAuthKey.", e);
            return false;
        }
    }

    private <T> T callSoterService(String methodName, T defaultValue,
            final SoterServiceOperation<T> operation) {
        final ISoterService currentSoterService = soterService;
        if (currentSoterService == null) {
            SLogger.w(TAG, "soter: %s skipped because SoterService is null", methodName);
            return defaultValue;
        }

        final SoterServiceTimeoutMonitor timeoutMonitor = new SoterServiceTimeoutMonitor(
                methodName, serviceCallExecutor.getCallTimeoutMillis());
        SoterServiceCallExecutor.CallResult<T> callResult = serviceCallExecutor.call(methodName,
                new SoterServiceCallExecutor.SoterServiceCall<T>() {
                    @Override
                    public T call() throws Exception {
                        timeoutMonitor.start();
                        try {
                            return operation.call(currentSoterService);
                        } finally {
                            timeoutMonitor.finish();
                        }
                    }
                });
        if (callResult.isSuccess()) {
            return callResult.getValue();
        }

        if (callResult.getStatus() == SoterServiceCallExecutor.Status.TIMEOUT) {
            SLogger.e(TAG, "soter: %s call wait timeout: %dms, timeout report pending",
                    methodName, serviceCallExecutor.getCallTimeoutMillis());
        } else if (callResult.getStatus() == SoterServiceCallExecutor.Status.POOL_FULL) {
            SLogger.e(TAG, "soter: %s skipped because all SoterService workers are occupied", methodName);
        } else if (callResult.getStatus() == SoterServiceCallExecutor.Status.INTERRUPTED) {
            SLogger.e(TAG, "soter: %s interrupted while waiting for SoterService", methodName);
        } else {
            Exception exception = callResult.getException();
            SLogger.printErrStackTrace(TAG, exception, "soter: " + methodName + " fail: ");
            SReporter.reportError(ERR_ANDROID_AIDL_EXCEPTION, "SoterService aidl: " + methodName + ".", exception);
        }
        return defaultValue;
    }

    private final class SoterServiceTimeoutMonitor {
        private final String methodName;
        private final long callTimeoutMillis;
        private final AtomicBoolean timeoutReported = new AtomicBoolean(false);
        private final Runnable maxWaitTimeoutRunnable = new Runnable() {
            @Override
            public void run() {
                if (timeoutReported.compareAndSet(false, true)) {
                    reportTimeout(">" + TIMEOUT_REPORT_MAX_WAIT_SECONDS + "s");
                }
            }
        };

        private long startTimeMillis;

        SoterServiceTimeoutMonitor(String methodName, long callTimeoutMillis) {
            this.methodName = methodName;
            this.callTimeoutMillis = callTimeoutMillis;
        }

        void start() {
            startTimeMillis = SystemClock.elapsedRealtime();
            timeoutReportHandler.postDelayed(maxWaitTimeoutRunnable, TIMEOUT_REPORT_MAX_WAIT_MILLIS);
        }

        void finish() {
            long elapsedMillis = SystemClock.elapsedRealtime() - startTimeMillis;
            timeoutReportHandler.removeCallbacks(maxWaitTimeoutRunnable);
            if (elapsedMillis > callTimeoutMillis && timeoutReported.compareAndSet(false, true)) {
                if (elapsedMillis >= TIMEOUT_REPORT_MAX_WAIT_MILLIS) {
                    reportTimeout(">" + TIMEOUT_REPORT_MAX_WAIT_SECONDS + "s");
                } else {
                    reportTimeout(elapsedMillis + "ms");
                }
            }
        }

        private void reportTimeout(String timeout) {
            String message = "SoterService aidl: " + methodName + " timeout: " + timeout;
            SLogger.e(TAG, "soter: %s", message);
            SReporter.reportError(ERR_ANDROID_AIDL_CALL_TIMEOUT, message);
        }
    }

    private interface SoterServiceOperation<T> {
        T call(ISoterService soterService) throws Exception;
    }
}
