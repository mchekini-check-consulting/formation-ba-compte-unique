package com.example.compteunique.rachat;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/** AV-11 (CU-340) : abattement utilisé et option fiscale d'une cliente, par année civile d'exécution. */
@Entity
@Table(schema = "rachat", name = "annee_fiscale")
public class AnneeFiscale {

	/** Cliente et année civile. */
	@Embeddable
	public record Cle(UUID customerId, int annee) implements Serializable {
	}

	@EmbeddedId
	private Cle cle;

	private BigDecimal abattementUtilise;

	@Enumerated(EnumType.STRING)
	private OptionFiscale optionFiscale;

	/** Rachat qui a fixé l'option. */
	private UUID optionRachatId;

	protected AnneeFiscale() {
	}

	AnneeFiscale(Cle cle) {
		this.cle = cle;
		this.abattementUtilise = BigDecimal.ZERO;
	}

	void utiliser(BigDecimal abattement) {
		abattementUtilise = abattementUtilise.add(abattement);
	}

	/** Le premier choix vaut pour toute l'année : sans effet si une option est déjà fixée. */
	void fixer(OptionFiscale option, UUID rachat) {
		if (optionFiscale == null) {
			optionFiscale = option;
			optionRachatId = rachat;
		}
	}

	void liberer() {
		optionFiscale = null;
		optionRachatId = null;
	}

	public Cle getCle() {
		return cle;
	}

	public BigDecimal getAbattementUtilise() {
		return abattementUtilise;
	}

	public OptionFiscale getOptionFiscale() {
		return optionFiscale;
	}

	public UUID getOptionRachatId() {
		return optionRachatId;
	}

}
