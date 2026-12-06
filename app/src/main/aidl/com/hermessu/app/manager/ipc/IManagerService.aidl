// IManagerService.aidl
package com.hermessu.app.manager.ipc;

import android.content.pm.PackageInfo;
import rikka.parcelablelist.ParcelableListSlice;

interface IManagerService {
    ParcelableListSlice<PackageInfo> getPackages(int flags);

    int[] getUserIds();
}