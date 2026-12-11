package com.esp.pult;

interface Link {
    interface Listener {
        void state(String detail, boolean ready, boolean ended);
        void reply(Command command, String reply, long elapsedMillis);
    }

    void start();
    String send(Command command);
    void close();
}
