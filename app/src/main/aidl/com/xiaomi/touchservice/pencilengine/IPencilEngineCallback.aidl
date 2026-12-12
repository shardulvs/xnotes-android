// Local declaration of the callback side of Xiaomi's on-device Pencil Engine
// Binder interface (engine 0.3.2, see XiaomiPencilEngine). Only the wire
// shape is declared here; no Xiaomi code or SDK is included.
package com.xiaomi.touchservice.pencilengine;

interface IPencilEngineCallback {
    void onEvent(int type, int arg1, int arg2);
}
