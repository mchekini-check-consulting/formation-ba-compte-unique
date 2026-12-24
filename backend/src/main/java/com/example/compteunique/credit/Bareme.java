package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-584 : une valeur datée d'un barème de crédit (V73). Jamais modifiée, sauf le retrait d'une valeur de test.
@Entity
@Table(schema = "credit", name = "bareme")
public class Bareme {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 60)
	private TypeBareme type;

	@Column(nullable = false, precision = 14, scale = 4)
	private BigDecimal valeur;

	@Column(name = "date_debut", nullable = false)
	private LocalDate dateDebut;

	@Column(name = "date_fin")
	private LocalDate dateFin;

	@Column(nullable = false, length = 200)
	private String source;

	@Column(name = "de_test", nullable = false)
	private boolean deTest;

	@Column(name = "ajoute_le", nullable = false)
	private OffsetDateTime ajouteLe;

	@Column(name = "retiree_le")
	private OffsetDateTime retireeLe;

	protected Bareme() {
	}

	@SuppressWarnings("java:S107")
	Bareme(TypeBareme type, BigDecimal valeur, LocalDate dateDebut, LocalDate dateFin, String source, boolean deTest,
			OffsetDateTime ajouteLe) {
		this.type = type;
		this.valeur = valeur;
		this.dateDebut = dateDebut;
		this.dateFin = dateFin;
		this.source = source;
		this.deTest = deTest;
		this.ajouteLe = ajouteLe;
	}

	void retirer(OffsetDateTime quand) {
		this.retireeLe = quand;
	}

	boolean commenceAu(LocalDate jour) {
		return !dateDebut.isAfter(jour);
	}

	boolean termineAvant(LocalDate jour) {
		return dateFin != null && dateFin.isBefore(jour);
	}

	public Long getId() {
		return id;
	}

	public TypeBareme getType() {
		return type;
	}

	public BigDecimal getValeur() {
		return valeur;
	}

	public LocalDate getDateDebut() {
		return dateDebut;
	}

	public LocalDate getDateFin() {
		return dateFin;
	}

	public String getSource() {
		return source;
	}

	public boolean isDeTest() {
		return deTest;
	}

	public OffsetDateTime getAjouteLe() {
		return ajouteLe;
	}

	public OffsetDateTime getRetireeLe() {
		return retireeLe;
	}

}
