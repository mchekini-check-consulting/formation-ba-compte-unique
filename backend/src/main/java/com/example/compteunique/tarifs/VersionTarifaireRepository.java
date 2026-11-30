package com.example.compteunique.tarifs;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.example.compteunique.catalogue.CatalogueService.Produit;

interface VersionTarifaireRepository extends JpaRepository<VersionTarifaire, Long> {

	/** De la plus récente à la plus ancienne. */
	List<VersionTarifaire> findByProduitOrderByEnVigueurDepuisDescIdDesc(Produit produit);

}
