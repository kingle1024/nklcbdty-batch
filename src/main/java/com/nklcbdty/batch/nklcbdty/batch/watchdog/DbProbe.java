package com.nklcbdty.batch.nklcbdty.batch.watchdog;

/** 감시 대상 하나가 DB 에 붙어 있는지 본다. */
interface DbProbe {

    enum Result {
        UP,
        DOWN,
        /** 답이 없어 알 수 없다(기동 중, 배포 중, 중지됨 포함). */
        UNKNOWN
    }

    Result check() throws InterruptedException;
}
