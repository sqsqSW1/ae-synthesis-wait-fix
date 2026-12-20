package local.aediag;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/** The daemon receives text only. It never reads a world, recipe, item or scheduler. */
public final class Sink {
    private static final ArrayBlockingQueue<String> QUEUE = new ArrayBlockingQueue<>(64);
    private static final AtomicLong DROPPED = new AtomicLong();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    static volatile boolean enabled;
    private Sink() {}

    public static synchronized void start(Path dir) throws IOException {
        if (enabled) return;
        Files.createDirectories(dir);
        Thread t = new Thread(() -> writeLoop(dir), "AE-Diag-Writer");
        t.setDaemon(true);
        enabled = true;
        t.start();
        send("AE Dispatch Diagnostics 0.1.0 | GTL 1.4.5.5 | 只读模式已启动。等待服务端 GRAPH 作业。\n"
           + "  数量按原始单位显示。mB=流体，x=物品；候选库存为采样时的单次需求，不保证允许发配。\n"
           + "  订单原因与单项事件分开记录；轮次上限是本轮剩余额度，接单次数与加工次数分开计算。\n");
    }

    static void send(String msg) {
        if (enabled && !QUEUE.offer("[" + TIME.format(LocalDateTime.now()) + "] " + msg))
            DROPPED.incrementAndGet();
    }

    private static void writeLoop(Path dir) {
        Path file = dir.resolve("latest.log");
        try {
            if (Files.exists(file)) rotate(dir);
            long bytes=0;
            while (true) {
                String s=QUEUE.take();
                long skipped=DROPPED.getAndSet(0);
                if (skipped>0) s="写入队列已满，跳过 "+skipped+" 条记录\n"+s;
                byte[] data=s.getBytes(StandardCharsets.UTF_8);
                if (bytes+data.length>12*1024*1024) {rotate(dir); bytes=0;}
                Files.write(file,data,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                bytes+=data.length;
            }
        } catch (Exception failure) {
            enabled=false;
            QUEUE.clear();
            System.err.println("[AE Dispatch Diagnostics] Logging stopped: "+failure);
        }
    }

    private static void rotate(Path dir) throws IOException {
        for(int i=3;i>=1;i--) {
            Path from=dir.resolve(i==1?"latest.log":"previous-"+(i-1)+".log");
            if(Files.exists(from))
                Files.move(from,dir.resolve("previous-"+i+".log"),StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
