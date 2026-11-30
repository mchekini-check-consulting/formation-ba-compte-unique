package com.example.compteunique.tarifs;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import com.example.compteunique.catalogue.CatalogueService.Produit;

// CU-529 : version des conditions tarifaires d'un produit, jamais modifiée.
@Entity
@Table(schema = "tarifs", name = "version_tarifaire")
public class VersionTarifaire {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	private Produit produit;

	private String version;

	private LocalDate dateEffet;

	private OffsetDateTime enVigueurDepuis;

	@OneToMany(cascade = CascadeType.PERSIST, fetch = FetchType.EAGER)
	@JoinColumn(name = "version_id", nullable = false, updatable = false)
	private List<TauxProduit> taux = new ArrayList<>();

	protected VersionTarifaire() {
	}

	VersionTarifaire(Produit produit, String version, LocalDate dateEffet, OffsetDateTime enVigueurDepuis) {
		this.produit = produit;
		this.version = version;
		this.dateEffet = dateEffet;
		this.enVigueurDepuis = enVigueurDepuis;
	}

	VersionTarifaire avec(TypeFrais type, BigDecimal tauxPct) {
		taux.add(new TauxProduit(type, tauxPct));
		return this;
	}

	/** Taux en % ; null : non renseigné (jamais 0). */
	public BigDecimal taux(TypeFrais type) {
		return taux.stream().filter(t -> t.getTypeFrais() == type).findFirst()
				.orElseThrow(() -> new IllegalStateException("Taux absent de la version " + version + " : " + type))
				.getTauxPct();
	}

	public Produit getProduit() {
		return produit;
	}

	public String getVersion() {
		return version;
	}

	public LocalDate getDateEffet() {
		return dateEffet;
	}

	public OffsetDateTime getEnVigueurDepuis() {
		return enVigueurDepuis;
	}

}
