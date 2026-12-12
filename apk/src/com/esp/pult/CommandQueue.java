package com.esp.pult;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.concurrent.TimeUnit;

final class CommandQueue {
    private final ArrayDeque<Command> entries = new ArrayDeque<>();
    private final int limit;

    CommandQueue(int limit) { this.limit = limit; }

    synchronized boolean offer(Command command) {
        if (command.name.equals("panic")) entries.clear();
        entries.removeIf(c -> c.isMotion() && System.nanoTime()-c.created>150000000L);

        Command last = entries.peekLast();
        if(last!=null && command.name.equals("game") && last.name.equals("game")){
            try{
                if(PadKeys.merge(last.args,command.args)){entries.removeLast();entries.addLast(command);return true;}
            }catch(NumberFormatException ignored){}
        }
        if(entries.size()>=limit && command.name.equals("game")){
            entries.removeIf(c->c.name.equals("game"));
        }
        Command combined = last == null ? null : last.mergeMotion(command);
        if (combined != null) {
            entries.removeLast();
            entries.addLast(combined);
            return true;
        }
        if (entries.size() >= limit) {
            if (command.isMotion()) return false;
            Iterator<Command> iterator = entries.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().isMotion()) {
                    iterator.remove();
                    break;
                }
            }
            if (entries.size() >= limit) return false;
        }
        entries.addLast(command);
        notifyAll();
        return true;
    }

    synchronized Command poll() { return entries.pollFirst(); }

    synchronized Command poll(long millis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        long remain;
        while (entries.isEmpty() && (remain = deadline - System.nanoTime()) > 0) {
            TimeUnit.NANOSECONDS.timedWait(this, remain);
        }
        return entries.pollFirst();
    }

    synchronized void clear() { entries.clear(); }
}
