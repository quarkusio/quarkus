package io.quarkus.scheduler.common.runtime;

import com.cronutils.mapper.CronMapper;
import com.cronutils.model.Cron;
import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;

public class CronParser {

    private final CronType cronType;

    private final com.cronutils.parser.CronParser cronParser;

    public CronParser(CronType cronType) {
        this.cronType = cronType;
        this.cronParser = new com.cronutils.parser.CronParser(CronDefinitionBuilder.instanceDefinitionFor(cronType));
    }

    public CronType cronType() {
        return cronType;
    }

    public Cron parse(String value) {
        return cronParser.parse(value);
    }

    public Cron mapToQuartz(Cron cron) {
        switch (cronType) {
            case QUARTZ:
                return cron;
            case UNIX:
                return CronMapper.fromUnixToQuartz().map(cron);
            case CRON4J:
                return CronMapper.fromCron4jToQuartz().map(cron);
            case SPRING:
            case SPRING53:
                return CronMapper.fromSpringToQuartz().map(cron);
            default:
                throw new IllegalStateException("Unsupported cron type: " + cronType);
        }
    }

}
