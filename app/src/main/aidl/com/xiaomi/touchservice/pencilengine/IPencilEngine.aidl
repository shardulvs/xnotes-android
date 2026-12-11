// Local declaration of Xiaomi's on-device Pencil Engine Binder interface
// (engine 0.3.2, see XiaomiPencilEngine). Method order matters: it fixes
// the Binder transaction numbers, so do not reorder. No Xiaomi code or SDK
// is included; the service itself ships with HyperOS.
package com.xiaomi.touchservice.pencilengine;

import com.xiaomi.touchservice.pencilengine.IPencilEngineCallback;

interface IPencilEngine {
    void registerCallback(IPencilEngineCallback callback);
    void unregisterCallback();
    int sendCommand(int operation, int value);
    void registerCallbackWithPackage(IPencilEngineCallback callback, String packageName);
}
