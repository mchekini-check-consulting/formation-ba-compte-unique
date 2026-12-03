package com.example.compteunique.gestion;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

// GL-01 (CU-525) : une ligne de la dernière répartition validée d'un contrat en gestion libre.
@Entity
@Table(schema = "gestion", name = "repartition_libre")
@IdClass(RepartitionLibre.Cle.class)
public class RepartitionLibre {

	/** Clé : contrat et rang de la ligne. */
	public static class Cle implements Serializable {

		private static final long serialVersionUID = 1L;

		private String numeroContrat;

		private int rang;

		protected Cle() {
		}

		@Override
		public boolean equals(Object autre) {
			return autre instanceof Cle c && rang == c.rang && Objects.equals(numeroContrat, c.numeroContrat);
		}

		@Override
		public int hashCode() {
			return Objects.hash(numeroContrat, rang);
		}

	}

	@Id
	private String numeroContrat;

	@Id
	private int rang;

	private String codeSupport;

	private BigDecimal partPct;

	private OffsetDateTime valideeLe;

	protected RepartitionLibre() {
	}

	RepartitionLibre(String numeroContrat, int rang, String codeSupport, BigDecimal partPct, OffsetDateTime valideeLe) {
		this.numeroContrat = numeroContrat;
		this.rang = rang;
		this.codeSupport = codeSupport;
		this.partPct = partPct;
		this.valideeLe = valideeLe;
	}

	public String getCodeSupport() {
		return codeSupport;
	}

	public BigDecimal getPartPct() {
		return partPct;
	}

	public OffsetDateTime getValideeLe() {
		return valideeLe;
	}

}
