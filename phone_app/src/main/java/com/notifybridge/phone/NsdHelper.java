package com.notifybridge.phone;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.net.InetAddress;
import java.util.LinkedList;
import java.util.Queue;

public class NsdHelper {

    private static final String TAG = "NsdHelper";
    public static final String SERVICE_TYPE = "_notifybridge._tcp.";

    public interface DiscoveryCallback {
        void onTvDiscovered(String name, String ip, int port);
    }

    private final NsdManager nsdManager;
    private final DiscoveryCallback callback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private NsdManager.DiscoveryListener discoveryListener;
    private boolean isDiscovering = false;

    private final Queue<NsdServiceInfo> resolveQueue = new LinkedList<>();
    private boolean isResolving = false;

    public NsdHelper(Context context, DiscoveryCallback callback) {
        this.nsdManager = (NsdManager) context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
        this.callback = callback;
    }

    public synchronized void startDiscovery() {
        if (isDiscovering || nsdManager == null) return;

        discoveryListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                Log.e(TAG, "Discovery failed to start: " + errorCode);
                stopDiscovery();
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                Log.e(TAG, "Discovery failed to stop: " + errorCode);
            }

            @Override
            public void onDiscoveryStarted(String serviceType) {
                Log.i(TAG, "Service discovery started: " + serviceType);
                isDiscovering = true;
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
                Log.i(TAG, "Discovery stopped: " + serviceType);
                isDiscovering = false;
            }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                Log.i(TAG, "Service found: " + serviceInfo.getServiceName());
                if (!SERVICE_TYPE.contains(serviceInfo.getServiceType()) && !serviceInfo.getServiceType().contains("_notifybridge")) {
                    return;
                }
                enqueueResolve(serviceInfo);
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {
                Log.i(TAG, "Service lost: " + serviceInfo.getServiceName());
            }
        };

        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Exception e) {
            Log.e(TAG, "Failed to call discoverServices: " + e.getMessage());
        }
    }

    private synchronized void enqueueResolve(NsdServiceInfo serviceInfo) {
        resolveQueue.add(serviceInfo);
        processResolveQueue();
    }

    private synchronized void processResolveQueue() {
        if (isResolving || resolveQueue.isEmpty() || nsdManager == null) {
            return;
        }

        final NsdServiceInfo nextService = resolveQueue.poll();
        if (nextService == null) return;

        isResolving = true;
        try {
            nsdManager.resolveService(nextService, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    Log.w(TAG, "Resolve failed for " + serviceInfo.getServiceName() + ", code: " + errorCode);
                    onResolveFinished();
                }

                @Override
                public void onServiceResolved(NsdServiceInfo serviceInfo) {
                    Log.i(TAG, "Service resolved: " + serviceInfo.getServiceName());
                    InetAddress host = serviceInfo.getHost();
                    int port = serviceInfo.getPort();
                    String name = serviceInfo.getServiceName();

                    if (host != null && port > 0) {
                        String ip = host.getHostAddress();
                        if (ip != null && !ip.contains(":")) { // IPv4
                            mainHandler.post(() -> {
                                if (callback != null) {
                                    callback.onTvDiscovered(name, ip, port);
                                }
                            });
                        }
                    }
                    onResolveFinished();
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Exception during resolveService: " + e.getMessage());
            onResolveFinished();
        }
    }

    private synchronized void onResolveFinished() {
        isResolving = false;
        mainHandler.post(this::processResolveQueue);
    }

    public synchronized void stopDiscovery() {
        if (!isDiscovering || nsdManager == null || discoveryListener == null) return;
        try {
            nsdManager.stopServiceDiscovery(discoveryListener);
        } catch (Exception ignored) {}
        isDiscovering = false;
        discoveryListener = null;
        resolveQueue.clear();
        isResolving = false;
    }
}
