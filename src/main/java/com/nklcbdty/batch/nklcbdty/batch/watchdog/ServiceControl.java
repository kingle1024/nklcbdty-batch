package com.nklcbdty.batch.nklcbdty.batch.watchdog;

/** 감시 대상(service) 의 상태를 보고 컨테이너를 내렸다 올리는 통로. 시험에서는 가짜로 바꾼다. */
interface ServiceControl {

    enum Probe {
        /** 서비스가 DB 에 붙어 있다. */
        UP,
        /** 서비스는 답하는데 DB 에 못 붙는다. */
        DB_DOWN,
        /** 서비스가 답을 안 한다(기동 중, 배포 중, 중지됨 포함). */
        NO_ANSWER
    }

    enum KeyCheck { OK, REJECTED, UNKNOWN }

    Probe probe() throws InterruptedException;

    boolean stop() throws InterruptedException;

    boolean start() throws InterruptedException;

    KeyCheck checkKey() throws InterruptedException;
}
