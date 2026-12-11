package co.fumigaplagas.operations.adapter.in.schedule;

import co.fumigaplagas.operations.application.usecase.MonthlySummaries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/** El dia 1 de cada mes (7:00 Bogota por defecto) publica el resumen del mes anterior; notifications envia el correo. */
@EnableScheduling
public class MonthlySummaryJob {
    private static final Logger log = LoggerFactory.getLogger(MonthlySummaryJob.class);
    private final MonthlySummaries summaries;
    private final TransactionTemplate tx;

    public MonthlySummaryJob(MonthlySummaries summaries, TransactionTemplate tx) {
        this.summaries = summaries;
        this.tx = tx;
    }

    @Scheduled(cron = "${fumiga.operations.monthly-summary-cron:0 0 7 1 * *}", zone = "America/Bogota")
    public void run() {
        // marcar "enviado" y escribir el evento en el outbox van en la misma transaccion
        Integer sent = tx.execute(s -> summaries.run());
        log.info("Resumenes mensuales publicados: {}", sent);
    }
}
