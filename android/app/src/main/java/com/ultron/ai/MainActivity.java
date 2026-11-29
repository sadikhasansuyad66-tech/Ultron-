package com.ultron.ai;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.webkit.*;
import android.graphics.Color;

public class MainActivity extends Activity {
    private WebView web;
    private PermissionRequest pendingWebPermission;
    private static final int PERMISSION_REQUEST = 41;
    private final String APP_URL = "https://sadikhasansuyad66-tech.github.io/Ultron/";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(2,8,18));
        getWindow().setNavigationBarColor(Color.rgb(2,8,18));
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(2,8,18));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setDatabaseEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    boolean wantsAudio = false, wantsVideo = false;
                    for (String r : request.getResources()) {
                        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantsAudio = true;
                        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsVideo = true;
                    }
                    boolean audioOk = !wantsAudio || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                    boolean cameraOk = !wantsVideo || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
                    if (audioOk && cameraOk) request.grant(request.getResources());
                    else {
                        pendingWebPermission = request;
                        java.util.ArrayList<String> ask = new java.util.ArrayList<>();
                        if (wantsAudio && !audioOk) ask.add(Manifest.permission.RECORD_AUDIO);
                        if (wantsVideo && !cameraOk) ask.add(Manifest.permission.CAMERA);
                        requestPermissions(ask.toArray(new String[0]), PERMISSION_REQUEST);
                    }
                });
            }
        });
        setContentView(web);
        if (state == null) web.loadUrl(APP_URL); else web.restoreState(state);
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == PERMISSION_REQUEST && pendingWebPermission != null) {
            boolean granted = results.length > 0;
            for (int r : results) granted &= r == PackageManager.PERMISSION_GRANTED;
            if (granted) pendingWebPermission.grant(pendingWebPermission.getResources());
            else pendingWebPermission.deny();
            pendingWebPermission = null;
        }
    }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override public void onBackPressed() { if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
