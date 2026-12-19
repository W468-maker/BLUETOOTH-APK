package com.abloq.btkiosk;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * מסך בלוטוס בלבד לשימוש במצב קיוסק.
 * האפליקציה אינה מכילה שום קישור או Intent להגדרות המערכת.
 */
public class MainActivity extends Activity {

    private static final int REQ_PERMS = 1001;

    private BluetoothAdapter btAdapter;
    private Switch powerSwitch;
    private Button scanButton;
    private TextView statusText;
    private ListView listView;
    private DeviceAdapter listAdapter;

    private final Map<String, BluetoothDevice> found = new LinkedHashMap<>();
    private final Set<String> pendingConnect = new HashSet<>();
    private BluetoothA2dp a2dp;
    private BluetoothHeadset headset;

    private boolean ignoreSwitch = false;
    private boolean scanning = false;
    private boolean autoScanTried = false;

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        btAdapter = bm != null ? bm.getAdapter() : null;

        buildUi();

        if (btAdapter == null) {
            statusText.setText("במכשיר זה אין בלוטוס");
            powerSwitch.setEnabled(false);
            scanButton.setEnabled(false);
            return;
        }

        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        registerReceiver(receiver, f);

        btAdapter.getProfileProxy(this, profileListener, BluetoothProfile.A2DP);
        btAdapter.getProfileProxy(this, profileListener, BluetoothProfile.HEADSET);

        requestNeededPermissions();
        updateUi();
        refreshList();
    }

    @Override
    protected void onStart() {
        super.onStart();
        enterKioskMode();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        if (btAdapter != null) {
            updateUi();
            refreshList();
            maybeAutoScan();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (btAdapter != null) {
            try {
                unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }
            try {
                if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery();
            } catch (SecurityException ignored) {
            }
            if (a2dp != null) btAdapter.closeProfileProxy(BluetoothProfile.A2DP, a2dp);
            if (headset != null) btAdapter.closeProfileProxy(BluetoothProfile.HEADSET, headset);
        }
    }

    /** כפתור חזור חסום - אין לאן לחזור. */
    @Override
    public void onBackPressed() {
        // בכוונה ריק
    }

    // ---------------------------------------------------------------- kiosk

    private void enterKioskMode() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && am.getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE) {
                // כשהאפליקציה מאושרת ב-ABLOQ (Device Owner) זה נועל בשקט.
                // אחרת המערכת תציג הודעת "הצמדת מסך".
                startLockTask();
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    // ---------------------------------------------------------------- UI

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#121212"));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(16), dp(32), dp(16), dp(16));

        TextView title = new TextView(this);
        title.setText("בלוטוס");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout powerRow = new LinearLayout(this);
        powerRow.setOrientation(LinearLayout.HORIZONTAL);
        powerRow.setGravity(Gravity.CENTER_VERTICAL);
        powerRow.setPadding(0, dp(16), 0, dp(8));

        statusText = new TextView(this);
        statusText.setTextColor(Color.LTGRAY);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        powerRow.addView(statusText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        powerSwitch = new Switch(this);
        powerSwitch.setScaleX(1.4f);
        powerSwitch.setScaleY(1.4f);
        powerSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                if (ignoreSwitch) return;
                setBluetoothPower(checked);
            }
        });
        powerRow.addView(powerSwitch, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(powerRow);

        scanButton = new Button(this);
        scanButton.setText("התחל סריקה");
        scanButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        scanButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleScan();
            }
        });
        root.addView(scanButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        TextView devicesLabel = new TextView(this);
        devicesLabel.setText("מכשירים");
        devicesLabel.setTextColor(Color.parseColor("#90CAF9"));
        devicesLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        devicesLabel.setPadding(0, dp(20), 0, dp(8));
        root.addView(devicesLabel);

        listView = new ListView(this);
        listView.setDividerHeight(1);
        listView.setDivider(new android.graphics.drawable.ColorDrawable(Color.parseColor("#2A2A2A")));
        listAdapter = new DeviceAdapter();
        listView.setAdapter(listAdapter);
        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                showDeviceActions(listAdapter.getItem(pos));
            }
        });
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private void updateUi() {
        if (btAdapter == null) return;
        int state = btAdapter.getState();
        boolean on = state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_TURNING_ON;
        ignoreSwitch = true;
        powerSwitch.setChecked(on);
        ignoreSwitch = false;

        switch (state) {
            case BluetoothAdapter.STATE_ON:
                statusText.setText("מופעל");
                break;
            case BluetoothAdapter.STATE_TURNING_ON:
                statusText.setText("מפעיל...");
                break;
            case BluetoothAdapter.STATE_TURNING_OFF:
                statusText.setText("מכבה...");
                break;
            default:
                statusText.setText("כבוי");
        }
        scanButton.setEnabled(state == BluetoothAdapter.STATE_ON);
        scanButton.setText(scanning ? "עצור סריקה" : "התחל סריקה");
    }

    // ---------------------------------------------------------------- permissions

    private boolean has(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasAllPermissions() {
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) return false;
        if (Build.VERSION.SDK_INT >= 31) {
            return has(Manifest.permission.BLUETOOTH_CONNECT) && has(Manifest.permission.BLUETOOTH_SCAN);
        }
        return true;
    }

    private void requestNeededPermissions() {
        if (hasAllPermissions()) return;
        List<String> need = new ArrayList<>();
        need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 31) {
            need.add(Manifest.permission.BLUETOOTH_CONNECT);
            need.add(Manifest.permission.BLUETOOTH_SCAN);
        }
        requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        updateUi();
        refreshList();
        maybeAutoScan();
    }

    private boolean isLocationOn() {
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return true;
        if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
        return lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    // ---------------------------------------------------------------- actions

    @SuppressWarnings("deprecation")
    private void setBluetoothPower(boolean on) {
        try {
            boolean ok = on ? btAdapter.enable() : btAdapter.disable();
            if (!ok) {
                Toast.makeText(this, "הפעולה לא הצליחה", Toast.LENGTH_SHORT).show();
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "אין הרשאה לשנות את מצב הבלוטוס", Toast.LENGTH_LONG).show();
        }
        updateUi();
    }

    private void maybeAutoScan() {
        if (autoScanTried || btAdapter == null) return;
        if (btAdapter.getState() != BluetoothAdapter.STATE_ON || !hasAllPermissions()) return;
        autoScanTried = true;
        startScan(false);
    }

    private void toggleScan() {
        try {
            if (scanning) {
                btAdapter.cancelDiscovery();
            } else {
                startScan(true);
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "חסרה הרשאה לסריקה", Toast.LENGTH_LONG).show();
        }
    }

    private void startScan(boolean userInitiated) {
        if (!hasAllPermissions()) {
            if (userInitiated) requestNeededPermissions();
            return;
        }
        if (!isLocationOn()) {
            // אי אפשר לפתוח את ההגדרות מכאן, לכן רק מודיעים.
            if (userInitiated) {
                Toast.makeText(this,
                        "הסריקה דורשת שהמיקום במכשיר יהיה מופעל. יש להפעיל אותו דרך ABLOQ.",
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        try {
            found.clear();
            if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery();
            if (!btAdapter.startDiscovery() && userInitiated) {
                Toast.makeText(this, "לא ניתן להתחיל סריקה", Toast.LENGTH_SHORT).show();
            }
        } catch (SecurityException e) {
            if (userInitiated) Toast.makeText(this, "חסרה הרשאה לסריקה", Toast.LENGTH_LONG).show();
        }
        refreshList();
    }

    private void showDeviceActions(final BluetoothDevice d) {
        if (d == null) return;
        final boolean connected = isConnected(d);
        final boolean bonded = safeBondState(d) == BluetoothDevice.BOND_BONDED;

        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        if (connected) {
            labels.add("נתק");
            actions.add(new Runnable() {
                public void run() {
                    disconnectDevice(d);
                }
            });
        } else {
            labels.add(bonded ? "התחבר" : "צמד והתחבר");
            actions.add(new Runnable() {
                public void run() {
                    connectDevice(d);
                }
            });
        }
        if (bonded) {
            labels.add("בטל צימוד");
            actions.add(new Runnable() {
                public void run() {
                    forgetDevice(d);
                }
            });
        }

        new AlertDialog.Builder(this)
                .setTitle(displayName(d))
                .setItems(labels.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        actions.get(which).run();
                    }
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    private void connectDevice(BluetoothDevice d) {
        try {
            if (btAdapter.isDiscovering()) btAdapter.cancelDiscovery();
            if (d.getBondState() == BluetoothDevice.BOND_NONE) {
                pendingConnect.add(d.getAddress());
                if (!d.createBond()) {
                    pendingConnect.remove(d.getAddress());
                    Toast.makeText(this, "הצימוד נכשל", Toast.LENGTH_SHORT).show();
                }
            } else {
                connectProfiles(d);
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "חסרה הרשאה", Toast.LENGTH_LONG).show();
        }
    }

    private void connectProfiles(BluetoothDevice d) {
        boolean tried = invokeProfile(a2dp, "connect", d);
        tried |= invokeProfile(headset, "connect", d);
        Toast.makeText(this,
                tried ? "מתחבר..." : "המכשיר מצומד. אם הוא אינו מתחבר אוטומטית, הפעל אותו וקרב אותו.",
                Toast.LENGTH_SHORT).show();
    }

    private void disconnectDevice(BluetoothDevice d) {
        boolean tried = invokeProfile(a2dp, "disconnect", d);
        tried |= invokeProfile(headset, "disconnect", d);
        if (!tried) Toast.makeText(this, "הניתוק לא הצליח", Toast.LENGTH_SHORT).show();
        refreshList();
    }

    private void forgetDevice(BluetoothDevice d) {
        try {
            Method m = d.getClass().getMethod("removeBond");
            m.invoke(d);
        } catch (Throwable t) {
            Toast.makeText(this, "ביטול הצימוד לא נתמך במכשיר זה", Toast.LENGTH_LONG).show();
        }
    }

    /** connect/disconnect הן שיטות מוסתרות ב-API, לכן קוראים להן דרך reflection. */
    private boolean invokeProfile(Object proxy, String method, BluetoothDevice d) {
        if (proxy == null) return false;
        try {
            Method m = proxy.getClass().getMethod(method, BluetoothDevice.class);
            Object r = m.invoke(proxy, d);
            return !(r instanceof Boolean) || (Boolean) r;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- device helpers

    private int safeBondState(BluetoothDevice d) {
        try {
            return d.getBondState();
        } catch (SecurityException e) {
            return BluetoothDevice.BOND_NONE;
        }
    }

    private boolean isConnected(BluetoothDevice d) {
        try {
            if (a2dp != null && a2dp.getConnectedDevices().contains(d)) return true;
            if (headset != null && headset.getConnectedDevices().contains(d)) return true;
        } catch (SecurityException ignored) {
        }
        return false;
    }

    private String displayName(BluetoothDevice d) {
        String n = null;
        try {
            n = d.getName();
        } catch (SecurityException ignored) {
        }
        return (n == null || n.isEmpty()) ? d.getAddress() : n;
    }

    private void refreshList() {
        if (btAdapter == null || listAdapter == null) return;
        Map<String, BluetoothDevice> all = new LinkedHashMap<>();
        if (btAdapter.getState() == BluetoothAdapter.STATE_ON) {
            try {
                for (BluetoothDevice d : btAdapter.getBondedDevices()) all.put(d.getAddress(), d);
            } catch (SecurityException ignored) {
            }
            for (Map.Entry<String, BluetoothDevice> e : found.entrySet()) {
                if (!all.containsKey(e.getKey())) all.put(e.getKey(), e.getValue());
            }
        }
        List<BluetoothDevice> list = new ArrayList<>(all.values());
        Collections.sort(list, new Comparator<BluetoothDevice>() {
            @Override
            public int compare(BluetoothDevice a, BluetoothDevice b) {
                int ra = rank(a), rb = rank(b);
                if (ra != rb) return ra - rb;
                return displayName(a).compareToIgnoreCase(displayName(b));
            }

            private int rank(BluetoothDevice d) {
                if (isConnected(d)) return 0;
                if (safeBondState(d) == BluetoothDevice.BOND_BONDED) return 1;
                return 2;
            }
        });
        listAdapter.setItems(list);
    }

    // ---------------------------------------------------------------- receivers

    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == BluetoothProfile.A2DP) a2dp = (BluetoothA2dp) proxy;
            if (profile == BluetoothProfile.HEADSET) headset = (BluetoothHeadset) proxy;
            refreshList();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.A2DP) a2dp = null;
            if (profile == BluetoothProfile.HEADSET) headset = null;
            refreshList();
        }
    };

    @SuppressWarnings("deprecation")
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (a == null) return;
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);

            switch (a) {
                case BluetoothAdapter.ACTION_STATE_CHANGED:
                    if (btAdapter.getState() == BluetoothAdapter.STATE_OFF) {
                        found.clear();
                        scanning = false;
                        autoScanTried = false;
                    }
                    updateUi();
                    refreshList();
                    if (btAdapter.getState() == BluetoothAdapter.STATE_ON) maybeAutoScan();
                    break;
                case BluetoothAdapter.ACTION_DISCOVERY_STARTED:
                    scanning = true;
                    updateUi();
                    break;
                case BluetoothAdapter.ACTION_DISCOVERY_FINISHED:
                    scanning = false;
                    updateUi();
                    break;
                case BluetoothDevice.ACTION_FOUND:
                    if (d != null) {
                        found.put(d.getAddress(), d);
                        refreshList();
                    }
                    break;
                case BluetoothDevice.ACTION_BOND_STATE_CHANGED:
                    if (d != null) {
                        int bs = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                        if (bs == BluetoothDevice.BOND_BONDED && pendingConnect.remove(d.getAddress())) {
                            connectProfiles(d);
                        } else if (bs == BluetoothDevice.BOND_NONE) {
                            pendingConnect.remove(d.getAddress());
                        }
                    }
                    refreshList();
                    break;
                default:
                    refreshList();
            }
        }
    };

    // ---------------------------------------------------------------- list adapter

    private class DeviceAdapter extends BaseAdapter {
        private List<BluetoothDevice> items = new ArrayList<>();

        void setItems(List<BluetoothDevice> list) {
            items = list;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public BluetoothDevice getItem(int pos) {
            return items.get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            TextView name;
            TextView state;
            if (convert == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(8), dp(14), dp(8), dp(14));
                name = new TextView(MainActivity.this);
                name.setTextColor(Color.WHITE);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                state = new TextView(MainActivity.this);
                state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                row.addView(name);
                row.addView(state);
                row.setTag(new TextView[]{name, state});
            } else {
                row = (LinearLayout) convert;
                TextView[] tv = (TextView[]) row.getTag();
                name = tv[0];
                state = tv[1];
            }

            BluetoothDevice d = items.get(pos);
            name.setText(displayName(d));
            if (isConnected(d)) {
                state.setText("מחובר");
                state.setTextColor(Color.parseColor("#81C784"));
            } else if (safeBondState(d) == BluetoothDevice.BOND_BONDING) {
                state.setText("מצמיד...");
                state.setTextColor(Color.parseColor("#FFB74D"));
            } else if (safeBondState(d) == BluetoothDevice.BOND_BONDED) {
                state.setText("מצומד");
                state.setTextColor(Color.LTGRAY);
            } else {
                state.setText("זמין");
                state.setTextColor(Color.GRAY);
            }
            return row;
        }
    }
}
