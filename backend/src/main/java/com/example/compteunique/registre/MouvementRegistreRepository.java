package com.example.compteunique.registre;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.compteunique.registre.MouvementRegistre.Type;

interface MouvementRegistreRepository extends JpaRepository<MouvementRegistre, Long> {

	/** Mouvements du contrat dans l'ordre du calcul : date de valeur, puis enregistrement. */
	List<MouvementRegistre> findByNumeroContratOrderByDateValeurAscIdAsc(String numeroContrat);

	Optional<MouvementRegistre> findByIdentifiant(UUID identifiant);

	boolean existsByMouvementAnnule(UUID mouvementAnnule);

	/** Mouvements venus des ordres exécutés de ce jour (ni reprise de test, ni correction). */
	long countByDateMetierAndEvenementOrigineIsNotNull(LocalDate dateMetier);

	List<MouvementRegistre> findTop50ByTypeOrderByIdDesc(Type type);

	@Query("select distinct m.numeroContrat from MouvementRegistre m order by m.numeroContrat")
	List<String> contrats();

	@Query("select distinct m.numeroContrat from MouvementRegistre m where m.type = :type order by m.numeroContrat")
	List<String> contratsAvec(@Param("type") Type type);

	@Query("select coalesce(max(m.id), 0) from MouvementRegistre m")
	long dernierId();

	/** Un mouvement et « exécution terminée » du même jour sont traités l'un après l'autre, même avec 2 réplicas. */
	@Query(value = "select 1 from pg_advisory_xact_lock(378, hashtext(:jour))", nativeQuery = true)
	Integer verrouillerJour(@Param("jour") String jour);

	/** Ouvre le droit de suppression pour cette transaction (purge de test seulement). */
	@Query(value = "select set_config('registre.purge_test', 'oui', true)", nativeQuery = true)
	String ouvrirPurge();

	/** Referme le droit de suppression dans la même transaction. */
	@Query(value = "select set_config('registre.purge_test', '', true)", nativeQuery = true)
	String fermerPurge();

	@Modifying
	@Query(value = "delete from registre.mouvement where numero_contrat in (:contrats)", nativeQuery = true)
	int supprimerContrats(@Param("contrats") Collection<String> contrats);

	@Modifying
	@Query(value = "delete from registre.mouvement m where m.type = 'REPRISE_TEST' or m.mouvement_annule in "
			+ "(select r.identifiant from registre.mouvement r where r.type = 'REPRISE_TEST')", nativeQuery = true)
	int supprimerReprises();

}
