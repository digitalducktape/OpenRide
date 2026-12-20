// Contract from https://github.com/doudar/AfferFree (v0.3.0, MIT license).
package org.afferfree.client;

import android.os.Bundle;

oneway interface IMetricsListener {
    void onMetrics(in Bundle sample);
    void onDisconnected();
}
