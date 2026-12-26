package com.example.compteunique.decouverte;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.compteunique.decouverte.DocumentsProduits.Document;
import com.example.compteunique.decouverte.DocumentsProduits.Produit;

// CU-705 : une lecture qui a servi à un contrat (servie_le) ne compte plus pour le suivant.
interface ConsultationDocumentRepository extends JpaRepository<ConsultationDocument, Long> {

	/** Dernière ouverture de cette version du document : c'est elle que la case cochée complète. */
	Optional<ConsultationDocument> findFirstByCustomerIdAndProduitAndDocumentAndVersionDocumentAndServieLeIsNullOrderByIdDesc(
			UUID customerId, Produit produit, Document document, String versionDocument);

	/** Dernière case cochée sur une ouverture de cette version du document (CU-711 : sa date est affichée). */
	Optional<ConsultationDocument> findFirstByCustomerIdAndProduitAndDocumentAndVersionDocumentAndCocheLeIsNotNullAndServieLeIsNullOrderByCocheLeDesc(
			UUID customerId, Produit produit, Document document, String versionDocument);

	@Modifying
	@Query("update ConsultationDocument c set c.souscriptionId = :souscription where c.customerId = :cliente "
			+ "and c.produit = :produit and c.servieLe is null and c.souscriptionId is null")
	void rattacher(@Param("cliente") UUID cliente, @Param("produit") Produit produit,
			@Param("souscription") Long souscription);

	@Modifying
	@Query("update ConsultationDocument c set c.souscriptionId = :souscription, c.servieLe = :le "
			+ "where c.customerId = :cliente and c.produit = :produit and c.servieLe is null")
	void servir(@Param("cliente") UUID cliente, @Param("produit") Produit produit,
			@Param("souscription") Long souscription, @Param("le") OffsetDateTime le);

	@Modifying
	@Query("update ConsultationDocument c set c.servieLe = :le where c.customerId = :cliente "
			+ "and c.produit = :produit and c.servieLe is null and c.souscriptionId is null")
	void servirSansSouscription(@Param("cliente") UUID cliente, @Param("produit") Produit produit,
			@Param("le") OffsetDateTime le);

}
