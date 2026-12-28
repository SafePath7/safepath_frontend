package com.example.safepath_test1.wear.presentation

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.example.safepath_test1.wear.launch.WatchAppVisibility

class MainActivity : ComponentActivity() {
    // POST_NOTIFICATIONS: Android 13+에서는 실행 중 권한이라, WatchAppOpener의 대체 알림
    // (앱을 바로 띄우지 못할 때의 "눌러서 열기")이 실제로 뜨게 하려면 필요하다.
    // RECORD_AUDIO: 길안내 중 WatchVoiceRecorder가 마이크로 녹음하는 데 필요하다.
    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val permissions =
            buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        requestPermissions.launch(permissions.toTypedArray())
        setContent { WearApp() }
    }

    // 화면이 보이는 동안에는 launch 패키지의 리스너 서비스들이 앱을 다시 열지 않는다(WatchAppVisibility 참고).
    override fun onStart() {
        super.onStart()
        WatchAppVisibility.isVisible = true
    }

    override fun onStop() {
        WatchAppVisibility.isVisible = false
        super.onStop()
    }
}
