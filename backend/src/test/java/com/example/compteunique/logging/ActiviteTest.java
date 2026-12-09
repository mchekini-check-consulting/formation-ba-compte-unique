package com.example.compteunique.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ActiviteTest {

    private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    private enum Produit { PER }

    private enum Mode { LIBRE, PILOTEE }

    @AfterEach
    void nettoyer() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("Champs typés de la ligne en cours, avec leur nom dans Grafana")
    void champsDeLaLigneEnCours() {
        Activite.Ligne ligne = Activite.ouvrir();
        try {
            Activite.cliente(CLIENTE);
            Activite.contrat("PER-1A2B3C4D");
            Activite.produit(Produit.PER);
            Activite.montant(new BigDecimal("100"));
            Activite.profil("EQUILIBRE");
            Activite.modes(null, Mode.PILOTEE);
            Activite.date(LocalDate.of(2026, 12, 9));
            Activite.nombre(3);
            Activite.rejetes(1);
            Activite.montantTotal(new BigDecimal("1234.5"));

            assertThat(ligne.champs()).containsExactly(
                    Map.entry("cliente", CLIENTE.toString()),
                    Map.entry("contrat", "PER-1A2B3C4D"),
                    Map.entry("produit", "PER"),
                    Map.entry("montant", "100.00"),
                    Map.entry("profil", "EQUILIBRE"),
                    Map.entry("ancienMode", "aucun"),
                    Map.entry("nouveauMode", "PILOTEE"),
                    Map.entry("date", "2026-12-09"),
                    Map.entry("nombre", "3"),
                    Map.entry("rejetes", "1"),
                    Map.entry("montantTotal", "1234.50"));
            assertThat(ligne.message()).isNull();
            assertThat(ligne.refus()).isFalse();
        } finally {
            Activite.fermer(ligne);
        }
    }

    @Test
    @DisplayName("Code ou numéro d'une autre forme (texte libre, e-mail…) : remplacé par « invalide »")
    void codeInvalideJamaisEcrit() {
        Activite.Ligne ligne = Activite.ouvrir();
        try {
            Activite.contrat("marie.dupont@exemple.fr");
            Activite.motif("Solde insuffisant pour Marie");
            Activite.montantCentimes(12_345);

            assertThat(ligne.champs()).containsEntry("contrat", Activite.INVALIDE)
                    .containsEntry("motif", Activite.INVALIDE).containsEntry("montant", "123.45");
        } finally {
            Activite.fermer(ligne);
        }
    }

    @Test
    @DisplayName("Valeurs absentes ignorées ; refus et résultat remplacent le message de l'annotation")
    void absentsResultatEtRefus() {
        Activite.Ligne ligne = Activite.ouvrir();
        try {
            Activite.cliente(null);
            Activite.contrat(null);
            Activite.produit(null);
            Activite.montant(null);
            Activite.motif(null);
            Activite.profil(null);
            Activite.date(null);
            Activite.montantTotal(null);
            Activite.modes(Mode.LIBRE, null);
            Activite.resultat("souscription en attente");
            assertThat(ligne.message()).isEqualTo("souscription en attente");

            Activite.refus("virement renvoyé", "COMPTE_CLOTURE");
            Activite.sansLigne();

            assertThat(ligne.champs()).containsExactly(Map.entry("ancienMode", "LIBRE"),
                    Map.entry("motif", "COMPTE_CLOTURE"));
            assertThat(ligne.message()).isEqualTo("virement renvoyé");
            assertThat(ligne.refus()).isTrue();
            assertThat(ligne.sansLigne()).isTrue();
        } finally {
            Activite.fermer(ligne);
        }
    }

    @Test
    @DisplayName("Hors d'une méthode @LogMetier (test, appel interne) : sans effet")
    void sansLigneOuverteSansEffet() {
        Activite.cliente(CLIENTE);
        Activite.resultat("rien");
        Activite.refus("rien", "X");
        Activite.sansLigne();

        Activite.Ligne ligne = Activite.ouvrir();
        try {
            assertThat(ligne.champs()).isEmpty();
        } finally {
            Activite.fermer(ligne);
        }
    }

    @Test
    @DisplayName("Lignes imbriquées : chaque méthode remplit la sienne")
    void lignesImbriquees() {
        Activite.Ligne externe = Activite.ouvrir();
        Activite.Ligne interne = Activite.ouvrir();
        Activite.nombre(1);
        Activite.fermer(interne);
        Activite.nombre(2);
        Activite.fermer(externe);

        assertThat(interne.champs()).containsEntry("nombre", "1");
        assertThat(externe.champs()).containsEntry("nombre", "2");
    }

    @Test
    @DisplayName("Autre cliente, changement, traitement : ligne info (couche service) écrite tout de suite hors "
            + "transaction")
    void lignesDirectesHorsTransaction() {
        try (CaptureLogs logs = CaptureLogs.de(Activite.class)) {
            Activite.autreCliente("VirementService.signer", "virement reçu", CLIENTE, 2_500);
            Activite.changement("PublicationStatutProfil.changer", "profil à revalider", CLIENTE);
            Activite.traitement("Registre.calculerSiComplet", "positions calculées", LocalDate.of(2026, 12, 9), 4);

            assertThat(logs.lignes()).extracting(CaptureLogs.Ligne::niveau, CaptureLogs.Ligne::message)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple("INFO", "virement reçu"),
                            org.assertj.core.groups.Tuple.tuple("INFO", "profil à revalider"),
                            org.assertj.core.groups.Tuple.tuple("INFO", "positions calculées"));
            assertThat(logs.lignes().getFirst().mdc()).containsEntry("layer", "service")
                    .containsEntry("method", "VirementService.signer")
                    .containsEntry("cliente", CLIENTE.toString()).containsEntry("montant", "25.00");
            assertThat(logs.lignes().get(2).mdc()).containsEntry("date", "2026-12-09").containsEntry("nombre", "4");
        }
    }

    @Test
    @DisplayName("Dans une transaction : la ligne n'est écrite qu'une fois l'enregistrement fait")
    void ligneApresEnregistrement() {
        TransactionSynchronizationManager.initSynchronization();
        try (CaptureLogs logs = CaptureLogs.de(Activite.class)) {
            Activite.changement("PublicationStatutProfil.changer", "profil à revalider", CLIENTE);
            assertThat(logs.lignes()).isEmpty();

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

            assertThat(logs.lignes()).singleElement().extracting(CaptureLogs.Ligne::message)
                    .isEqualTo("profil à revalider");
        }
    }

    @Test
    @DisplayName("CU-543 : motif d'un refus levé par une exception, sans écraser un motif plus précis déjà posé")
    void motifSiAbsent() {
        Activite.Ligne ligne = Activite.ouvrir();
        try {
            Activite.motifSiAbsent(null);
            assertThat(ligne.champs()).doesNotContainKey("motif");
            Activite.motifSiAbsent("CODE_SMS_FAUX");
            Activite.motifSiAbsent("AUTRE");
            assertThat(ligne.champs()).containsEntry("motif", "CODE_SMS_FAUX");
        } finally {
            Activite.fermer(ligne);
        }
        Activite.Ligne autre = Activite.ouvrir();
        try {
            Activite.motifSiAbsent("Code faux de Marie");
            assertThat(autre.champs()).containsEntry("motif", Activite.INVALIDE);
        } finally {
            Activite.fermer(autre);
        }
        Activite.motifSiAbsent("SANS_ACTION"); // hors action : rien, aucune erreur
    }
}
