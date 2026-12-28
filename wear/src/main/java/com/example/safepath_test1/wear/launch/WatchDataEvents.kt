package com.example.safepath_test1.wear.launch

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem

/**
 * 받은 값들 중 경로가 [path]이고 새로 쓰였거나 바뀐 것(TYPE_CHANGED)만 골라 [action]에 넘긴다.
 * launch 패키지의 리스너 서비스들이 onDataChanged에서 같은 방식으로 거른다.
 */
internal inline fun DataEventBuffer.forEachChanged(path: String, action: (DataItem) -> Unit) {
    for (event in this) {
        if (event.type != DataEvent.TYPE_CHANGED) continue
        if (event.dataItem.uri.path != path) continue
        action(event.dataItem)
    }
}
