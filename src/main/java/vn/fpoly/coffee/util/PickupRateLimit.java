package vn.fpoly.coffee.util;

import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

public final class PickupRateLimit {
    private static final long WINDOW=Duration.ofMinutes(1).toNanos();
    private static final int PER_CLIENT=20, MAX_CLIENTS=4096;
    private final LinkedHashMap<String,Visit> clients=new LinkedHashMap<>();

    private record Visit(long started,Set<String> requests) {}

    public synchronized void check(String client,String requestId) {
        long now=System.nanoTime();
        var older=clients.values().iterator();
        while(older.hasNext()) {
            if(now-older.next().started()<WINDOW) break;
            older.remove();
        }
        var visit=clients.get(client);
        if(visit!=null && visit.requests().contains(requestId)) return;
        if(visit==null ? clients.size()>=MAX_CLIENTS : visit.requests().size()>=PER_CLIENT)
            throw ApiProblem.fail(429,"Có nhiều lần đặt trước. Vui lòng thử lại sau một phút.");
        if(visit==null) {
            visit=new Visit(now,new HashSet<>());
            clients.put(client,visit);
        }
        visit.requests().add(requestId);
    }
}
