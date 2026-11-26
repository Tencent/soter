// ISoterService.aidl
package com.tencent.soter.soterserver;

// Declare any non-default types here with import statements

import com.tencent.soter.soterserver.SoterExportResult;
import com.tencent.soter.soterserver.SoterSessionResult;
import com.tencent.soter.soterserver.SoterSignResult;
import com.tencent.soter.soterserver.SoterExtraParam;

interface ISoterService {
    /**
     * Demonstrates some basic types that you can use as parameters
     * and return values in AIDL.
     */

    int generateAppSecureKey(int uid) = 0;

    SoterExportResult getAppSecureKey(int uid) = 1;

    boolean hasAskAlready(int uid) = 2;

    int generateAuthKey(int uid, String kname) = 3;

    int removeAuthKey(int uid, String kname) = 4;

    SoterExportResult getAuthKey(int uid, String kname) = 5;

    int removeAllAuthKey(int uid) = 6;

    boolean hasAuthKey(int uid, String kname) = 7;

    SoterSessionResult initSigh(int uid, String kname, String challenge) = 8;

    SoterSignResult finishSign(long signSession) = 9;

    int getVersion() = 11;

    SoterExtraParam getExtraParam(String key) = 12;
}
