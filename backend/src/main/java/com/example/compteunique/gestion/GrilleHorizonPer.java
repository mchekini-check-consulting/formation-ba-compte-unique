package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-314 : une ligne de la grille PER par horizon (profil, à partir de annees_min années avant la retraite).
// Valeurs fictives tant que a_valider est vrai ; la conformité les relève dans l'arrêté du 7 août 2019 modifié.
@Entity
@Table(schema = "gestion", name = "grille_horizon_per")
public class GrilleHorizonPer {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	private ProfilGestion profil;

	private int anneesMin;

	private BigDecimal partMinFaibleRisquePct;

	private BigDecimal partMinNonCotePct;

	/** Part du fonds en euros (décision PO du 30/11/2026) ; 0 : il n'est pas dans la grille. */
	private BigDecimal partFondsEurosPct = BigDecimal.ZERO;

	private boolean aValider;

	/** CU-467 : valeurs par défaut (celles de la mise en place de la grille). */
	private BigDecimal defautFaibleRisquePct;

	private BigDecimal defautNonCotePct;

	/** CU-544 : part du fonds en euros par défaut (75, 50 ou 25 % selon le profil). */
	private BigDecimal defautFondsEurosPct;

	private OffsetDateTime modifieLe;

	protected GrilleHorizonPer() {
	}

	GrilleHorizonPer(ProfilGestion profil, int anneesMin, BigDecimal faibleRisque, BigDecimal nonCote,
			OffsetDateTime le) {
		this.profil = profil;
		this.anneesMin = anneesMin;
		this.aValider = true;
		this.defautFaibleRisquePct = faibleRisque;
		this.defautNonCotePct = nonCote;
		modifier(faibleRisque, nonCote, le);
	}

	void modifier(BigDecimal faibleRisque, BigDecimal nonCote, OffsetDateTime le) {
		this.partMinFaibleRisquePct = faibleRisque;
		this.partMinNonCotePct = nonCote;
		this.modifieLe = le;
	}

	void fondsEuros(BigDecimal part) {
		this.partFondsEurosPct = part;
	}

	public BigDecimal getPartFondsEurosPct() {
		return partFondsEurosPct;
	}

	public BigDecimal getDefautFaibleRisquePct() {
		return defautFaibleRisquePct;
	}

	public BigDecimal getDefautNonCotePct() {
		return defautNonCotePct;
	}

	public BigDecimal getDefautFondsEurosPct() {
		return defautFondsEurosPct;
	}

	public Long getId() {
		return id;
	}

	public ProfilGestion getProfil() {
		return profil;
	}

	public int getAnneesMin() {
		return anneesMin;
	}

	public BigDecimal getPartMinFaibleRisquePct() {
		return partMinFaibleRisquePct;
	}

	public BigDecimal getPartMinNonCotePct() {
		return partMinNonCotePct;
	}

	public boolean isAValider() {
		return aValider;
	}

	public OffsetDateTime getModifieLe() {
		return modifieLe;
	}

}
