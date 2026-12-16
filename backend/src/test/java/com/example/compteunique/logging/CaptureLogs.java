package com.example.compteunique.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.LoggerFactory;

/**
 * Lignes écrites par un logger, avec le contexte MDC copié au moment du log (il est restauré juste après). Le niveau
 * debug est capté pendant la capture (CU-543 : détail technique en debug), puis le niveau d'origine est remis.
 */
public final class CaptureLogs extends AppenderBase<ILoggingEvent> implements AutoCloseable {

    public record Ligne(String niveau, String message, Map<String, String> mdc) {
    }

    private final Logger logger;
    private final Level niveauOrigine;
    private final List<Ligne> lignes = new CopyOnWriteArrayList<>();

    private CaptureLogs(String source) {
        logger = (Logger) LoggerFactory.getLogger(source);
        niveauOrigine = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        start();
        logger.addAppender(this);
    }

    public static CaptureLogs de(Class<?> source) {
        return new CaptureLogs(source.getName());
    }

    /** Journal désigné par son nom (ex. TECH-18 : lignes toujours visibles). */
    public static CaptureLogs de(String nom) {
        return new CaptureLogs(nom);
    }

    @Override
    protected void append(ILoggingEvent event) {
        lignes.add(new Ligne(event.getLevel().toString(), event.getFormattedMessage(),
                Map.copyOf(event.getMDCPropertyMap())));
    }

    public List<Ligne> lignes() {
        return List.copyOf(lignes);
    }

    /** Lignes visibles au niveau info (qualif, preprod) : sans le détail technique debug. */
    public List<Ligne> lignesInfo() {
        return lignes.stream().filter(ligne -> !"DEBUG".equals(ligne.niveau())).toList();
    }

    @Override
    public void close() {
        logger.detachAppender(this);
        logger.setLevel(niveauOrigine);
        stop();
    }
}
