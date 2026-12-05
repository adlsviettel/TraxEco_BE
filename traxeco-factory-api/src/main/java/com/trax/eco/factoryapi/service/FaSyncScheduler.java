package com.trax.eco.factoryapi.service;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ScheduledFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.repository.FaSchemaInitializer;
import com.trax.eco.factoryapi.repository.FaSyncRepository;
import com.trax.eco.factoryapi.repository.FaSyncRepository.SyncConfig;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Lập lịch đồng bộ theo giờ cấu hình trong dbo.FA_SyncConfig (chỉnh trên giao diện, áp dụng ngay).
 * Dùng scheduler riêng (không bật @EnableScheduling) để không ảnh hưởng các bean @Scheduled dùng chung.
 */
@Component
public class FaSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(FaSyncScheduler.class);
    private static final DateTimeFormatter OUT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final FaSchemaInitializer schema;
    private final FaSyncRepository repo;
    private final FaSyncService sync;
    private final ZoneId zone;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    private final List<ScheduledFuture<?>> futures = new ArrayList<>();
    private final List<String> crons = new ArrayList<>();

    public FaSyncScheduler(FaSchemaInitializer schema, FaSyncRepository repo, FaSyncService sync,
            FactoryApiProperties props) {
        this.schema = schema;
        this.repo = repo;
        this.sync = sync;
        ZoneId z;
        try {
            z = ZoneId.of(props.sync().zone());
        } catch (Exception e) {
            z = ZoneId.systemDefault();
        }
        this.zone = z;
    }

    @PostConstruct
    void start() {
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("fa-sync-sched-");
        scheduler.setDaemon(true);
        scheduler.initialize();
        try {
            reload();
        } catch (Exception e) {
            log.error("[FactoryAPI] Cannot load sync schedule: {}", e.getMessage());
        }
    }

    @PreDestroy
    void stop() {
        scheduler.shutdown();
    }

    public ZoneId zone() {
        return zone;
    }

    /** Huỷ lịch cũ, đọc FA_SyncConfig và lên lịch lại. */
    public synchronized void reload() {
        futures.forEach(f -> f.cancel(false));
        futures.clear();
        crons.clear();
        if (!schema.isReady()) {
            log.warn("[FactoryAPI] Schema not ready — schedule not loaded");
            return;
        }
        SyncConfig cfg = repo.getConfig();
        if (!cfg.enabled()) {
            log.info("[FactoryAPI] Auto sync is DISABLED");
            return;
        }
        for (LocalTime t : parseTimes(cfg.scheduleTimes())) {
            String cron = String.format("0 %d %d * * *", t.getMinute(), t.getHour());
            crons.add(cron);
            futures.add(scheduler.schedule(sync::runScheduled, new CronTrigger(cron, zone)));
        }
        int iv = cfg.intervalMinutes();
        if (iv > 0) {
            String ivCron = intervalToCron(iv);
            if (ivCron != null) {
                crons.add(ivCron);
                futures.add(scheduler.schedule(sync::runInterval, new CronTrigger(ivCron, zone)));
            } else {
                futures.add(scheduler.scheduleWithFixedDelay(sync::runInterval, java.time.Duration.ofMinutes(iv)));
            }
        }
        log.info("[FactoryAPI] Auto sync scheduled at {} + interval={}m ({})", cfg.scheduleTimes(), iv, zone);
    }

    private static String intervalToCron(int minutes) {
        if (minutes == 15 || minutes == 30) {
            return "0 */" + minutes + " * * * *";
        }
        if (minutes % 60 == 0) {
            int hrs = minutes / 60;
            if (hrs == 1) return "0 0 * * * *";
            if (hrs > 1 && hrs <= 12) return "0 0 */" + hrs + " * * *";
        }
        return null;
    }

    public synchronized List<String> nextRuns() {
        TreeSet<ZonedDateTime> next = new TreeSet<>();
        ZonedDateTime now = ZonedDateTime.now(zone);
        for (String c : crons) {
            ZonedDateTime n = CronExpression.parse(c).next(now);
            if (n != null) next.add(n);
        }
        return next.stream().limit(4).map(OUT::format).toList();
    }

    /** "05:00" hoặc "05:00, 13:30" -> danh sách giờ (bỏ trùng, sắp xếp). */
    public static List<LocalTime> parseTimes(String s) {
        TreeSet<LocalTime> out = new TreeSet<>();
        if (s != null) {
            for (String part : s.split("[,;\\s]+")) {
                String p = part.trim();
                if (p.isEmpty()) continue;
                if (!p.matches("^([01]?\\d|2[0-3]):[0-5]\\d$")) {
                    throw new IllegalArgumentException("Giờ không hợp lệ: '" + p + "' (định dạng HH:mm)");
                }
                String[] hm = p.split(":");
                out.add(LocalTime.of(Integer.parseInt(hm[0]), Integer.parseInt(hm[1])));
            }
        }
        if (out.size() > 12) throw new IllegalArgumentException("Tối đa 12 mốc giờ mỗi ngày");
        return new ArrayList<>(out);
    }

    public static String formatTimes(List<LocalTime> times) {
        return String.join(",", times.stream().map(t -> String.format("%02d:%02d", t.getHour(), t.getMinute())).toList());
    }
}
