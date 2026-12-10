package com.example.compteunique.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;

/**
 * CU-543 (PO 10/12/2026, scénario 6) : sépare nos lignes de celles des bibliothèques (Hibernate, Spring, Kafka...).
 * Seules nos lignes peuvent porter le champ layer, donc partir vers Grafana « Logs métier » ; une ligne de
 * bibliothèque écrite pendant une action hérite du contexte (layer) mais est écrite sans lui (logback-spring.xml),
 * car elle peut contenir des données personnelles (contenu d'une fiche, valeurs d'une requête).
 */
public class FiltreApplication extends Filter<ILoggingEvent> {

	static final String PAQUET_APPLICATION = "com.example.compteunique.";

	private boolean application = true;

	/** true : ne laisse passer que nos lignes ; false : que celles des bibliothèques. */
	public void setApplication(boolean application) {
		this.application = application;
	}

	@Override
	public FilterReply decide(ILoggingEvent evenement) {
		boolean nouvelle = evenement.getLoggerName().startsWith(PAQUET_APPLICATION);
		return nouvelle == application ? FilterReply.NEUTRAL : FilterReply.DENY;
	}

}
