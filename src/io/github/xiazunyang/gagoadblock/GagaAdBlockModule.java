package io.github.xiazunyang.gagoadblock;

import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * Blocks the two promotional ads shown by 光速虚拟机 (com.vphonegaga.titan):
 *
 * <ol>
 *   <li>the splash ad loaded from {@code StartActivity} through
 *       {@code ADHelper.loadStartAd}; and</li>
 *   <li>the full-screen video ad loaded while an instance is starting through
 *       {@code ADHelper.loadSplashAd} in the {@code :instanceN} process.</li>
 * </ol>
 *
 * <p>The module treats both loads as "no ad available" and invokes the app's own
 * {@code IADLoadCallback.onADLoadResult(false)} callback on the calling thread.  The
 * activity therefore follows its normal no-fill path instead of showing an ad.  The
 * matching show methods are also made no-ops as a safeguard for a preloaded ad.</p>
 */
public final class GagaAdBlockModule extends XposedModule {
    private static final String TAG = "GagaAdBlock";
    private static final String TARGET_PACKAGE = "com.vphonegaga.titan";
    private static final String AD_HELPER_CLASS =
            "com.vphonegaga.titan.ads.ADHelper";
    private static final String AD_LOAD_CALLBACK_CLASS =
            "com.vphonegaga.titan.ads.IADLoadCallback";

    private static final String[] BLOCKED_LOAD_METHODS = {
            "loadStartAd",      // entry splash ad (main process)
            "loadSplashAd",     // ad shown while an instance is starting (:instanceN)
            "loadLauncherAD"    // follow-up launcher ad, guarded as well
    };

    private static final String[] BLOCKED_SHOW_METHODS = {
            "showStartAd",
            "showSplashAd",
            "showLauncherAd"
    };

    private String processName = "";
    private boolean installed;
    private final List<XposedInterface.HookHandle> hookHandles = new ArrayList<>();
    private Class<?> adLoadCallbackClass;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
        Log.i(TAG, "module loaded in " + processName);
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (installed || !TARGET_PACKAGE.equals(param.getPackageName())) {
            return;
        }
        installed = true;
        try {
            install(param.getClassLoader());
        } catch (Throwable t) {
            Log.e(TAG, "failed to install ad-block hooks", t);
            log(Log.ERROR, TAG, "failed to install ad-block hooks: " + t);
        }
    }

    private void install(ClassLoader classLoader) throws Exception {
        Class<?> adHelper = Class.forName(AD_HELPER_CLASS, false, classLoader);
        adLoadCallbackClass = Class.forName(AD_LOAD_CALLBACK_CLASS, false, classLoader);

        for (String name : BLOCKED_LOAD_METHODS) {
            hookLoad(adHelper, name);
        }
        for (String name : BLOCKED_SHOW_METHODS) {
            hookShow(adHelper, name);
        }

        Log.i(TAG, "hooks installed in " + processName
                + " (loads=" + BLOCKED_LOAD_METHODS.length
                + ", shows=" + BLOCKED_SHOW_METHODS.length + ")");
        log(Log.INFO, TAG, "hooks installed in " + processName);
    }

    private void hookLoad(Class<?> adHelper, String methodName) throws Exception {
        Method method = findMethod(adHelper, methodName, 2);
        if (method == null) {
            Log.w(TAG, "missing " + AD_HELPER_CLASS + "." + methodName);
            return;
        }
        hookHandles.add(hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object callback = chain.getArg(1);
                    Log.i(TAG, "blocked " + methodName + " in " + processName);
                    if (callback != null) {
                        try {
                            // Invoke through the public interface: the app's callback is an
                            // anonymous package-private class, which can fail reflective access
                            // if its concrete class is used.
                            Method onResult = adLoadCallbackClass.getMethod(
                                    "onADLoadResult", boolean.class);
                            onResult.invoke(callback, false);
                        } catch (Throwable t) {
                            Log.e(TAG, "callback dispatch failed for " + methodName, t);
                        }
                    }
                    return null;
                }));
    }

    private void hookShow(Class<?> adHelper, String methodName) throws Exception {
        int parameterCount = "showLauncherAd".equals(methodName) ? 1 : 2;
        Method method = findMethod(adHelper, methodName, parameterCount);
        if (method == null) {
            Log.w(TAG, "missing " + AD_HELPER_CLASS + "." + methodName);
            return;
        }
        hookHandles.add(hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Log.i(TAG, "suppressed " + methodName + " in " + processName);
                    return null;
                }));
    }

    private static Method findMethod(Class<?> type, String name, int parameterCount) {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals(name)
                    && method.getParameterCount() == parameterCount) {
                return method;
            }
        }
        return null;
    }
}
