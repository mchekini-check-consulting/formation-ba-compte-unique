package com.example.compteunique.virement;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.virement.SeuilAtteint.Seuil;

/**
 * CU-707 : seuils au-delà desquels le conseiller doit donner son accord, par jour, par semaine (lundi à dimanche) et par
 * mois, heure de Paris. Le montant du seuil est compris. Comptent les virements exécutés, tous bénéficiaires confondus,
 * sauf ceux que le conseiller a autorisés ; un virement recrédité n'est plus « exécuté ».
 */
@Component
class SeuilsVirement {

	static final String INTERRUPTEUR = "gros-virements";

	private final VirementRepository virements;
	private final Fonctionnalites fonctionnalites;
	private final long jourCentimes;
	private final long semaineCentimes;
	private final long moisCentimes;

	SeuilsVirement(VirementRepository virements, Fonctionnalites fonctionnalites,
			@Value("${app.virements.seuil-jour-centimes}") long jourCentimes,
			@Value("${app.virements.seuil-semaine-centimes}") long semaineCentimes,
			@Value("${app.virements.seuil-mois-centimes}") long moisCentimes) {
		this.virements = virements;
		this.fonctionnalites = fonctionnalites;
		this.jourCentimes = jourCentimes;
		this.semaineCentimes = semaineCentimes;
		this.moisCentimes = moisCentimes;
	}

	boolean actif() {
		return Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR));
	}

	/** Premier seuil atteint par ce virement : jour, puis semaine, puis mois. Vide si l'interrupteur est désactivé. */
	Optional<SeuilAtteint> atteint(Long compteId, long montantCentimes, OffsetDateTime maintenant, HttpStatus statut,
			boolean termine) {
		if (!actif()) {
			return Optional.empty();
		}
		for (Seuil seuil : Seuil.values()) {
			long total = total(seuil, compteId, maintenant) + montantCentimes;
			if (total >= limite(seuil)) {
				return Optional.of(new SeuilAtteint(statut, seuil, total, limite(seuil), termine));
			}
		}
		return Optional.empty();
	}

	/** Virements de la période déjà exécutés, sans ceux autorisés par le conseiller. */
	long total(Seuil seuil, Long compteId, OffsetDateTime maintenant) {
		LocalDate jour = maintenant.atZoneSameInstant(DateMetier.PARIS).toLocalDate();
		LocalDate debut = switch (seuil) {
			case JOUR -> jour;
			case SEMAINE -> jour.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
			case MOIS -> jour.withDayOfMonth(1);
		};
		return virements.totalDepuis(compteId, debut.atStartOfDay(DateMetier.PARIS).toOffsetDateTime());
	}

	private long limite(Seuil seuil) {
		return switch (seuil) {
			case JOUR -> jourCentimes;
			case SEMAINE -> semaineCentimes;
			case MOIS -> moisCentimes;
		};
	}

}
