package com.example.compteunique.gestion;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-338 : quota minimal de non coté de la gestion pilotée en assurance vie, par profil (loi Industrie verte).
@Entity
@Table(schema = "gestion", name = "quota_non_cote_av")
public class QuotaNonCoteAv {

	@Id
	@Enumerated(EnumType.STRING)
	private ProfilGestion profil;

	private BigDecimal partMinNonCotePct;

	/** Part du fonds en euros (décision PO du 30/11/2026) ; 0 : il n'est pas dans la grille. */
	private BigDecimal partFondsEurosPct = BigDecimal.ZERO;

	/** CU-467 : valeur par défaut. */
	private BigDecimal defautNonCotePct;

	/** CU-544 : part du fonds en euros par défaut (75, 50 ou 25 % selon le profil). */
	private BigDecimal defautFondsEurosPct;

	private OffsetDateTime modifieLe;

	protected QuotaNonCoteAv() {
	}

	QuotaNonCoteAv(ProfilGestion profil, BigDecimal partMinNonCotePct, OffsetDateTime le) {
		this.profil = profil;
		this.defautNonCotePct = partMinNonCotePct;
		modifier(partMinNonCotePct, le);
	}

	void modifier(BigDecimal part, OffsetDateTime le) {
		this.partMinNonCotePct = part;
		this.modifieLe = le;
	}

	void fondsEuros(BigDecimal part) {
		this.partFondsEurosPct = part;
	}

	public BigDecimal getPartFondsEurosPct() {
		return partFondsEurosPct;
	}

	public BigDecimal getDefautNonCotePct() {
		return defautNonCotePct;
	}

	public BigDecimal getDefautFondsEurosPct() {
		return defautFondsEurosPct;
	}

	public ProfilGestion getProfil() {
		return profil;
	}

	public BigDecimal getPartMinNonCotePct() {
		return partMinNonCotePct;
	}

	public OffsetDateTime getModifieLe() {
		return modifieLe;
	}

}
