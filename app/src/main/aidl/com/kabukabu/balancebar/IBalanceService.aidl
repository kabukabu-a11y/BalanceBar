package com.kabukabu.balancebar;

interface IBalanceService {
    // Shizuku UserService の終了用規定トランザクションコード
    void destroy() = 16777114;

    // 実行中プロセスの UID (2000=shell, 0=root) を返す
    int getUid() = 1;

    // "source|value|detail" 形式で現在の左右バランスを読み戻す
    String readBalanceWithSource() = 2;

    // AudioSystem.setMasterBalance と Settings.System(master_balance) の両方へ反映する
    // "ok|audio=...|settings=...|actual=..." または "error|..." を返す
    String writeBalance(float balance) = 3;
}
