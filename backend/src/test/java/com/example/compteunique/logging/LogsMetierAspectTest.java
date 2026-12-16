package com.example.compteunique.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.compteunique.logging.CaptureLogs.Ligne;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.data.repository.Repository;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Classes d'exemple internes (non statiques) : jamais détectées par le scan des composants des autres tests. */
class LogsMetierAspectTest {

    /** Refus métier de l'application (comme DemandeRefusee en 4xx). */
    static class RefusDeTest extends RuntimeException {

        private static final long serialVersionUID = 1L;

        RefusDeTest(String message) {
            super(message);
        }
    }

    record Tarif(String formule, int prix) {
    }

    class TarifService {

        @LogMetier(champs = {"formule", "resultat.prix"})
        public Tarif calculer(String formule, String email) {
            if ("inconnue".equals(formule)) {
                throw new IllegalArgumentException("formule inconnue");
            }
            return new Tarif(formule, 12);
        }

        public Tarif sansLog(String formule) {
            return new Tarif(formule, 0);
        }
    }

    /** TECH-18 : action dont la ligne de succès reste visible avec LOG_LEVEL=warn. */
    class CatalogueService {

        @LogMetier(message = "catalogue chargé")
        public void charger(boolean toujoursVisible) {
            if (toujoursVisible) {
                Activite.toujoursVisible();
            }
        }
    }

    interface Remise {

        int pourcentage(String formule);
    }

    /** Annotation sur la classe, appel par l'interface : champs approuvés retrouvés. */
    class RemiseService implements Remise {

        @Override
        @LogMetier(champs = "formule")
        public int pourcentage(String formule) {
            return 5;
        }
    }

    class TarifRepository implements Repository<Tarif, Long> {

        @LogMetier(champs = "resultat.taille")
        public List<Tarif> findByFormule(String formule) throws InterruptedException {
            if ("lente".equals(formule)) {
                Thread.sleep(LogsMetierAspect.SEUIL_DB_LENT_MS + 10);
            }
            return List.of(new Tarif(formule, 1), new Tarif(formule, 2));
        }

        @LogMetier
        public Optional<Tarif> findFirstByFormule(String formule) {
            throw new IllegalStateException("base indisponible");
        }
    }

    static class FormuleInconnueException extends RuntimeException {
    }

    @RestController
    class TarifControleur {

        @LogMetier(champs = {"formule", "resultat.prix"})
        @GetMapping("/tarifs/{formule}")
        public Tarif tarif(@PathVariable String formule, @RequestParam(required = false) String email) {
            if ("inconnue".equals(formule)) {
                throw new FormuleInconnueException();
            }
            return new Tarif(formule, 12);
        }

        @LogMetier
        @PostMapping("/tarifs/erreur")
        public void erreur() {
            throw new IllegalStateException("panne");
        }

        @GetMapping("/tarifs")
        public List<Tarif> lister() {
            return List.of();
        }

        @ExceptionHandler(FormuleInconnueException.class)
        @ResponseStatus(HttpStatus.NOT_FOUND)
        public void formuleInconnue() {
            // Le code 404 est porté par @ResponseStatus : rien d'autre à faire.
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T avecLogs(T cible) {
        AspectJProxyFactory fabrique = new AspectJProxyFactory(cible);
        fabrique.setProxyTargetClass(true);
        fabrique.addAspect(new LogsMetierAspect());
        return (T) fabrique.getProxy();
    }

    @Test
    void serviceEcritLesChampsObligatoiresEtApprouves() {
        TarifService service = avecLogs(new TarifService());

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            service.calculer("confort", "marie.dupont@exemple.fr");
            service.sansLog("confort");

            assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
                assertThat(ligne.niveau()).isEqualTo("INFO");
                assertThat(ligne.message()).isEqualTo("service call completed");
                assertThat(ligne.mdc()).containsEntry("layer", "service")
                        .containsEntry("method", "TarifService.calculer")
                        .containsEntry("formule", "confort")
                        .containsEntry("resultat.prix", "12")
                        .containsKey("durationMs")
                        .doesNotContainKey("err");
                assertThat(ligne.mdc().values()).doesNotContain("marie.dupont@exemple.fr");
            });
        }
    }

    @Test
    void ligneToujoursVisibleEcriteParSonPropreJournal() {
        CatalogueService service = avecLogs(new CatalogueService());

        try (CaptureLogs aspect = CaptureLogs.de(LogsMetierAspect.class);
                CaptureLogs visibles = CaptureLogs.de(LogsMetierAspect.TOUJOURS_VISIBLE)) {
            service.charger(true);
            service.charger(false);

            assertThat(visibles.lignes()).singleElement().satisfies(ligne -> {
                assertThat(ligne.niveau()).isEqualTo("INFO");
                assertThat(ligne.message()).isEqualTo("catalogue chargé");
                assertThat(ligne.mdc()).containsEntry("layer", "service")
                        .containsEntry("method", "CatalogueService.charger");
            });
            assertThat(aspect.lignes()).singleElement()
                    .satisfies(ligne -> assertThat(ligne.message()).isEqualTo("catalogue chargé"));
        }
        Activite.toujoursVisible(); // hors d'une action : sans effet
    }

    @Test
    void serviceAppeleParSonInterfaceGardeSesChamps() {
        AspectJProxyFactory fabrique = new AspectJProxyFactory(new RemiseService());
        fabrique.addInterface(Remise.class);
        fabrique.addAspect(new LogsMetierAspect());
        Remise remise = fabrique.getProxy();

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            remise.pourcentage("confort");

            assertThat(logs.lignes()).singleElement().satisfies(ligne -> assertThat(ligne.mdc())
                    .containsEntry("method", "RemiseService.pourcentage")
                    .containsEntry("formule", "confort"));
        }
    }

    @Test
    void serviceEnEchecEcritLaClasseDeLErreurSansResultat() {
        TarifService service = avecLogs(new TarifService());

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            assertThatThrownBy(() -> service.calculer("inconnue", null)).isInstanceOf(IllegalArgumentException.class);

            Ligne ligne = logs.lignes().getFirst();
            assertThat(ligne.niveau()).isEqualTo("WARN");
            assertThat(ligne.message()).isEqualTo("service call failed");
            assertThat(ligne.mdc()).containsEntry("err", "IllegalArgumentException")
                    .containsEntry("formule", "inconnue")
                    .doesNotContainKey("resultat.prix");
        }
    }

    @Test
    void repositoryEcritEnCoucheDbEtSignaleLesAppelsLents() throws InterruptedException {
        TarifRepository repository = avecLogs(new TarifRepository());

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            repository.findByFormule("confort");
            repository.findByFormule("lente");
            assertThatThrownBy(() -> repository.findFirstByFormule("confort"))
                    .isInstanceOf(IllegalStateException.class);

            assertThat(logs.lignes()).extracting(Ligne::niveau, Ligne::message).containsExactly(
                    tuple("INFO", "db call completed"),
                    tuple("WARN", "slow db call"),
                    tuple("WARN", "db call failed"));
            assertThat(logs.lignes().getFirst().mdc()).containsEntry("layer", "db")
                    .containsEntry("method", "TarifRepository.findByFormule")
                    .containsEntry("resultat.taille", "2");
            assertThat(Long.parseLong(logs.lignes().get(1).mdc().get("durationMs")))
                    .isGreaterThanOrEqualTo(LogsMetierAspect.SEUIL_DB_LENT_MS);
            assertThat(logs.lignes().get(2).mdc()).containsEntry("err", "IllegalStateException");
        }
    }

    private MockMvc mockMvc() {
        return MockMvcBuilders.standaloneSetup(avecLogs(new TarifControleur()))
                .addInterceptors(new LogsControleur())
                .build();
    }

    @Test
    void controleurEcritRouteStatutEtChampsApprouves() throws Exception {
        MockMvc mockMvc = mockMvc();

        try (CaptureLogs logs = CaptureLogs.de(LogsControleur.class)) {
            mockMvc.perform(get("/tarifs/confort").param("email", "marie.dupont@exemple.fr"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/tarifs/inconnue")).andExpect(status().isNotFound());
            mockMvc.perform(get("/tarifs")).andExpect(status().isOk());

            assertThat(logs.lignes()).hasSize(2);
            assertThat(logs.lignes().getFirst().mdc()).containsAllEntriesOf(Map.of(
                    "layer", "controller",
                    "method", "GET",
                    "route", "/tarifs/{formule}",
                    "status", "200",
                    "formule", "confort",
                    "resultat.prix", "12")).containsKey("durationMs");
            assertThat(logs.lignes().getFirst().mdc().values()).doesNotContain("marie.dupont@exemple.fr");
            assertThat(logs.lignes().get(1).mdc()).containsEntry("status", "404")
                    .containsEntry("formule", "inconnue")
                    .doesNotContainKey("resultat.prix");
            // CU-543 : la ligne de requête est un détail technique (debug) ; le refus est porté par la ligne métier.
            assertThat(logs.lignes()).extracting(CaptureLogs.Ligne::niveau).containsOnly("DEBUG");
        }
    }

    @Test
    void controleurEnErreurNonGereeEcritUn500() {
        MockMvc mockMvc = mockMvc();

        try (CaptureLogs logs = CaptureLogs.de(LogsControleur.class)) {
            assertThatThrownBy(() -> mockMvc.perform(post("/tarifs/erreur")))
                    .hasRootCauseInstanceOf(IllegalStateException.class);

            assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
                assertThat(ligne.niveau()).isEqualTo("ERROR");
                assertThat(ligne.message()).isEqualTo("erreur inattendue");
                assertThat(ligne.mdc()).containsEntry("status", "500").containsEntry("route", "/tarifs/erreur")
                        .containsEntry("err", "IllegalStateException");
            });
        }
    }

    class Abonnement {

        @LogMetier(message = "abonnement souscrit", messageEchec = "abonnement refusé")
        public void souscrire(String formule) {
            if ("inconnue".equals(formule)) {
                throw new RefusDeTest("formule inconnue");
            }
        }

        @LogMetier(message = "abonnement résilié")
        public void resilier(String formule) {
            throw new IllegalStateException("déjà résilié");
        }
    }

    class ServiceBavard {

        private final org.slf4j.Logger journal = org.slf4j.LoggerFactory.getLogger(ServiceBavard.class);

        @LogMetier
        public void agir() {
            journal.error("ligne écrite pendant l'appel");
        }
    }

    @Test
    void lesLignesEcritesPendantLAppelGardentLaCouche() {
        ServiceBavard service = avecLogs(new ServiceBavard());

        try (CaptureLogs logs = CaptureLogs.de(ServiceBavard.class)) {
            service.agir();

            assertThat(logs.lignes()).singleElement()
                    .satisfies(ligne -> assertThat(ligne.mdc()).containsEntry("layer", "service"));
        }
        assertThat(org.slf4j.MDC.get("layer")).isNull();
    }

    @Test
    void messagesMetierPourUnAppelReussiOuEnEchec() {
        Abonnement abonnement = avecLogs(new Abonnement());

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            abonnement.souscrire("confort");
            assertThatThrownBy(() -> abonnement.souscrire("inconnue")).isInstanceOf(RefusDeTest.class);
            assertThatThrownBy(() -> abonnement.resilier("confort")).isInstanceOf(IllegalStateException.class);

            assertThat(logs.lignes()).extracting(Ligne::niveau, Ligne::message).containsExactly(
                    tuple("INFO", "abonnement souscrit"),
                    tuple("WARN", "abonnement refusé"),
                    tuple("WARN", "service call failed"));
            assertThat(logs.lignes().get(1).mdc()).containsEntry("err", "RefusDeTest");
        }
    }

    /** CU-543 : un versement qui donne ses champs pendant l'appel (cliente, contrat, montant) et son résultat. */
    class Versement {

        @LogMetier(message = "versement signé", messageEchec = "versement refusé")
        public void signer(String issue) {
            Activite.cliente(java.util.UUID.fromString("00000000-0000-0000-0000-00000000000b"));
            Activite.contrat("AV-0001");
            Activite.montant(new java.math.BigDecimal("100"));
            switch (issue) {
                case "refus" -> throw new RefusDeTest("solde insuffisant");
                case "panne" -> throw new IllegalStateException("base indisponible");
                case "code" -> {
                    Activite.motifSiAbsent("CODE_SMS_FAUX");
                    throw new RefusDeTest("code faux");
                }
                case "renvoye" -> Activite.refus("versement renvoyé", "COMPTE_CLOTURE");
                case "attente" -> Activite.resultat("versement en attente");
                case "doublon" -> Activite.sansLigne();
                default -> {
                    // versement signé
                }
            }
        }
    }

    @Test
    @DisplayName("CU-543 : une ligne par action, avec ses champs ; refus en warn ; résultat, doublon en debug")
    void ligneDActionAvecSesChamps() {
        Versement versement = avecLogs(new Versement());

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            versement.signer("ok");
            assertThatThrownBy(() -> versement.signer("refus")).isInstanceOf(RefusDeTest.class);
            versement.signer("renvoye");
            versement.signer("attente");
            versement.signer("doublon");

            assertThat(logs.lignes()).extracting(Ligne::niveau, Ligne::message).containsExactly(
                    tuple("INFO", "versement signé"),
                    tuple("WARN", "versement refusé"),
                    tuple("WARN", "versement renvoyé"),
                    tuple("INFO", "versement en attente"),
                    tuple("DEBUG", "versement signé"));
            assertThat(logs.lignes().getFirst().mdc()).containsAllEntriesOf(Map.of(
                    "layer", "service",
                    "method", "Versement.signer",
                    "cliente", "00000000-0000-0000-0000-00000000000b",
                    "contrat", "AV-0001",
                    "montant", "100.00"));
            assertThat(logs.lignes().get(1).mdc()).containsEntry("err", "RefusDeTest")
                    .containsEntry("cliente", "00000000-0000-0000-0000-00000000000b");
            assertThat(logs.lignes().get(2).mdc()).containsEntry("motif", "COMPTE_CLOTURE");
            assertThat(logs.lignesInfo()).hasSize(4);
        }
    }

    @Test
    @DisplayName("CU-543 (PO 09/12/2026) : un refus porte son motif, code lisible, sur la ligne warn de l'action")
    void refusAvecSonMotif() {
        Versement versement = avecLogs(new Versement());

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            assertThatThrownBy(() -> versement.signer("code")).isInstanceOf(RefusDeTest.class);

            assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
                assertThat(ligne.niveau()).isEqualTo("WARN");
                assertThat(ligne.message()).isEqualTo("versement refusé");
                assertThat(ligne.mdc()).containsEntry("motif", "CODE_SMS_FAUX")
                        .containsEntry("err", "RefusDeTest")
                        .containsEntry("cliente", "00000000-0000-0000-0000-00000000000b");
            });
        }
    }

    /** Erreur de l'application qui se déclare panne (comme une indisponibilité en 503, ou la panne simulée). */
    static class IndisponibleDeTest extends RuntimeException implements NatureEchec {

        private static final long serialVersionUID = 1L;

        IndisponibleDeTest() {
            super("indisponible");
        }

        @Override
        public boolean technique() {
            return true;
        }
    }

    class Souscription {

        @LogMetier(message = "contrat souscrit", messageEchec = "souscription refusée")
        public void signer(String issue) {
            switch (issue) {
                case "refus" -> throw new RefusDeTest("code faux");
                case "indisponible" -> throw new IndisponibleDeTest();
                default -> throw new IllegalStateException("bug");
            }
        }
    }

    @Test
    @DisplayName("CU-543 (PO 10/12/2026) : échec technique « … en échec » avec err ; « … refusé » réservé aux refus métier")
    void echecTechniqueEnEchecRefusMetierRefuse() {
        Souscription souscription = avecLogs(new Souscription());
        Versement versement = avecLogs(new Versement());

        try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
            assertThatThrownBy(() -> souscription.signer("refus")).isInstanceOf(RefusDeTest.class);
            assertThatThrownBy(() -> souscription.signer("indisponible")).isInstanceOf(IndisponibleDeTest.class);
            assertThatThrownBy(() -> souscription.signer("bug")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> versement.signer("panne")).isInstanceOf(IllegalStateException.class);

            assertThat(logs.lignes()).extracting(Ligne::niveau, Ligne::message, ligne -> ligne.mdc().get("err"))
                    .containsExactly(
                            tuple("WARN", "souscription refusée", "RefusDeTest"),
                            tuple("WARN", "souscription en échec", "IndisponibleDeTest"),
                            tuple("WARN", "souscription en échec", "IllegalStateException"),
                            tuple("WARN", "versement en échec", "IllegalStateException"));
        }
        assertThat(LogsMetierAspect.enEchec("chargement du catalogue en échec"))
                .isEqualTo("chargement du catalogue en échec");
        assertThat(LogsMetierAspect.enEchec("ouverture du Livret A refusée")).isEqualTo("ouverture du Livret A en échec");
    }
}
