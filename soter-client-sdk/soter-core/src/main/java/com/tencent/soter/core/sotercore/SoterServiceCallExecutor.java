package com.tencent.soter.core.sotercore;

import com.tencent.soter.core.model.SLogger;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs synchronous SoterService Binder calls away from the caller thread.
 */
final class SoterServiceCallExecutor {
    private static final String TAG = "Soter.SoterServiceAdapter";

    private static final long DEFAULT_CALL_TIMEOUT_MILLIS = 2 * 1000L;
    private static final int MAX_WORKER_COUNT = 2;
    private static final long WORKER_KEEP_ALIVE_MILLIS = 60 * 1000L;

    private final long callTimeoutMillis;
    private final ThreadPoolExecutor executor;

    SoterServiceCallExecutor() {
        this(DEFAULT_CALL_TIMEOUT_MILLIS);
    }

    SoterServiceCallExecutor(long callTimeoutMillis) {
        if (callTimeoutMillis <= 0) {
            SLogger.e(TAG, "soter: invalid callTimeoutMillis: %d, use default: %d",
                    callTimeoutMillis, DEFAULT_CALL_TIMEOUT_MILLIS);
            callTimeoutMillis = DEFAULT_CALL_TIMEOUT_MILLIS;
        }
        this.callTimeoutMillis = callTimeoutMillis;
        this.executor = new ThreadPoolExecutor(
                0,
                MAX_WORKER_COUNT,
                WORKER_KEEP_ALIVE_MILLIS,
                TimeUnit.MILLISECONDS,
                new SynchronousQueue<Runnable>(),
                new SoterServiceThreadFactory(),
                new ThreadPoolExecutor.AbortPolicy());
    }

    <T> CallResult<T> call(String methodName, final SoterServiceCall<T> serviceCall) {
        if (serviceCall == null) {
            SLogger.e(TAG, "soter: service call is null, method: %s", methodName);
            return CallResult.callException(new IllegalArgumentException("serviceCall is null"));
        }

        Future<T> future;
        try {
            future = executor.submit(new Callable<T>() {
                @Override
                public T call() throws Exception {
                    return serviceCall.call();
                }
            });
        } catch (RejectedExecutionException e) {
            SLogger.e(TAG, "soter: service call rejected, method: %s, thread: %s, activeWorkers: %d, workers: %d",
                    methodName, Thread.currentThread().getName(), getActiveWorkerCount(), getWorkerCount());
            return CallResult.poolFull();
        }

        try {
            return CallResult.success(future.get(callTimeoutMillis, TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            // BinderProxy.transact may ignore interruption, so the worker remains occupied until it returns.
            future.cancel(true);
            SLogger.e(TAG, "soter: service call timeout, method: %s, thread: %s, timeout: %dms, activeWorkers: %d, workers: %d",
                    methodName, Thread.currentThread().getName(), callTimeoutMillis,
                    getActiveWorkerCount(), getWorkerCount());
            return CallResult.timeout();
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            SLogger.e(TAG, "soter: service call interrupted, method: %s, thread: %s, activeWorkers: %d, workers: %d",
                    methodName, Thread.currentThread().getName(), getActiveWorkerCount(), getWorkerCount());
            return CallResult.interrupted();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            SLogger.e(TAG, "soter: service call execution exception, method: %s, thread: %s, cause: %s",
                    methodName, Thread.currentThread().getName(), cause);
            if (cause instanceof Exception) {
                return CallResult.callException((Exception) cause);
            }
            return CallResult.callException(new Exception("SoterService call failed", cause));
        }
    }

    int getActiveWorkerCount() {
        return executor.getActiveCount();
    }

    int getWorkerCount() {
        return executor.getPoolSize();
    }

    long getCallTimeoutMillis() {
        return callTimeoutMillis;
    }

    interface SoterServiceCall<T> {
        T call() throws Exception;
    }

    enum Status {
        SUCCESS,
        CALL_EXCEPTION,
        TIMEOUT,
        POOL_FULL,
        INTERRUPTED
    }

    static final class CallResult<T> {
        private final Status status;
        private final T value;
        private final Exception exception;

        private CallResult(Status status, T value, Exception exception) {
            this.status = status;
            this.value = value;
            this.exception = exception;
        }

        static <T> CallResult<T> success(T value) {
            return new CallResult<T>(Status.SUCCESS, value, null);
        }

        static <T> CallResult<T> callException(Exception exception) {
            return new CallResult<T>(Status.CALL_EXCEPTION, null, exception);
        }

        static <T> CallResult<T> timeout() {
            return new CallResult<T>(Status.TIMEOUT, null, null);
        }

        static <T> CallResult<T> poolFull() {
            return new CallResult<T>(Status.POOL_FULL, null, null);
        }

        static <T> CallResult<T> interrupted() {
            return new CallResult<T>(Status.INTERRUPTED, null, null);
        }

        boolean isSuccess() {
            return status == Status.SUCCESS;
        }

        Status getStatus() {
            return status;
        }

        T getValue() {
            return value;
        }

        Exception getException() {
            return exception;
        }
    }

    private static final class SoterServiceThreadFactory implements ThreadFactory {
        private final AtomicInteger nextThreadId = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable runnable) {
            return new Thread(runnable, "SoterServiceCall-" + nextThreadId.getAndIncrement());
        }
    }
}
