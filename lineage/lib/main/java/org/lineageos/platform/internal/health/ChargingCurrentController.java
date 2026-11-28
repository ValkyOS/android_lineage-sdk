/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.platform.internal.health;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.ServiceManager;
import android.util.Log;

import lineageos.providers.LineageSettings;

import org.lineageos.platform.internal.health.LineageHealthFeature;

import vendor.lineage.health.ChargingControlSupportedMode;
import vendor.lineage.health.IChargingControl;

import java.io.PrintWriter;

public class ChargingCurrentController extends LineageHealthFeature {
    private static final long CURRENT_REAPPLY_DELAY_MS = 1500;

    private final ContentResolver mContentResolver;
    private final IChargingControl mChargingControl;
    private final Runnable mReapplyCurrentLimit = this::handleSettingChange;
    private final BroadcastReceiver mPowerConnectedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                if (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0) {
                    mHandler.removeCallbacks(mReapplyCurrentLimit);
                    return;
                }
            } else if (!Intent.ACTION_POWER_CONNECTED.equals(action)) {
                return;
            }

            mHandler.removeCallbacks(mReapplyCurrentLimit);
            mHandler.postDelayed(mReapplyCurrentLimit, CURRENT_REAPPLY_DELAY_MS);
        }
    };

    // Settings uri
    private final Uri CURRENT_LIMIT_URI = LineageSettings.System.getUriFor(
            LineageSettings.System.CHARGING_CURRENT_LIMIT);

    public ChargingCurrentController(Context context, Handler handler) {
        super(context, handler);

        mContentResolver = mContext.getContentResolver();
        mChargingControl = IChargingControl.Stub.asInterface(
                ServiceManager.waitForDeclaredService(
                        IChargingControl.DESCRIPTOR + "/default"));

        if (mChargingControl == null) {
            Log.i(TAG, "Lineage Health HAL not found");
        }
    }

    @Override
    public boolean isSupported() {
        if (mChargingControl == null) {
            return false;
        }
        try {
            return (mChargingControl.getSupportedMode()
                    & ChargingControlSupportedMode.CURRENT) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    // Charging current limit in microamperes, 0 = disabled
    private int getCurrentLimit() {
        return LineageSettings.System.getInt(mContentResolver,
                LineageSettings.System.CHARGING_CURRENT_LIMIT, 0);
    }

    @Override
    public void onStart() {
        if (mChargingControl == null) {
            return;
        }

        registerSettings(CURRENT_LIMIT_URI);
        final IntentFilter powerFilter = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        powerFilter.addAction(Intent.ACTION_BATTERY_CHANGED);
        mContext.registerReceiver(mPowerConnectedReceiver, powerFilter, null, mHandler,
                Context.RECEIVER_EXPORTED);
        handleSettingChange();
    }

    @Override
    public void onDestroy() {
        mHandler.removeCallbacks(mReapplyCurrentLimit);
        mContext.unregisterReceiver(mPowerConnectedReceiver);
        super.onDestroy();
    }

    private void handleSettingChange() {
        try {
            mChargingControl.setChargingCurrentLimit(getCurrentLimit());
        } catch (Exception e) {
            Log.e(TAG, "Failed to set charging current limit", e);
        }
    }

    @Override
    protected void onSettingsChanged(Uri uri) {
        handleSettingChange();
    }

    @Override
    public void dump(PrintWriter pw) {
        pw.println();
        pw.println("ChargingCurrentController Configuration:");
        pw.println("  Current limit (uA): " + getCurrentLimit());
        pw.println();
    }
}
