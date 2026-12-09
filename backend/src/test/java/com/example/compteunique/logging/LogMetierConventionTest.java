package com.example.compteunique.logging;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.compteunique.CompteUniqueApplication;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.util.ClassUtils;

/**
 * Garde-fou des logs métier (skill logs-metier) : chaque champ approuvé d'un {@link LogMetier} du code de
 * l'application existe, mène à une valeur simple et n'est ni une donnée personnelle ni un nom réservé.
 */
class LogMetierConventionTest {

    private static final String PAQUET = CompteUniqueApplication.class.getPackageName();

    /** Classes et interfaces (repositories) de l'application, hors classes de test. */
    private static List<Class<?>> classesDeLApplication() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scan = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return definition.getMetadata().isIndependent();
            }
        };
        scan.addIncludeFilter((lecteur, fabrique) -> true);
        List<Class<?>> classes = new ArrayList<>();
        for (var definition : scan.findCandidateComponents(PAQUET)) {
            Class<?> classe = ClassUtils.forName(definition.getBeanClassName(), null);
            if (!classe.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
                classes.add(classe);
            }
        }
        return classes;
    }

    /** Les champs désignent les paramètres par leur nom : compilation avec -parameters (spring-boot-starter-parent). */
    @Test
    void lesNomsDesParametresSontCompiles() throws NoSuchMethodException {
        Method methode = Champs.class.getMethod("erreurs", Method.class);
        assertThat(methode.getParameters()[0].getName()).isEqualTo("methode");
    }

    @Test
    void lesChampsApprouvesSontConformes() throws ClassNotFoundException {
        List<Class<?>> classes = classesDeLApplication();
        assertThat(classes).contains(CompteUniqueApplication.class, LogMetier.class);

        List<String> erreurs = classes.stream()
                .flatMap(classe -> Arrays.stream(classe.getDeclaredMethods()))
                .flatMap(methode -> Champs.erreurs(methode).stream())
                .toList();

        assertThat(erreurs).as("champs de @LogMetier à corriger").isEmpty();
    }

    /**
     * CU-543 scénario 6 : les champs d'une ligne d'action forment une liste fermée ; aucun ne désigne une donnée
     * personnelle (nom, prénom, e-mail, téléphone, adresse, IBAN, mot de passe, code SMS, jeton, adresse IP), ni
     * l'identifiant de connexion (PO 09/12/2026 : la cliente = sa clé interne), ni un nom réservé.
     */
    @Test
    void lesChampsDesLignesDActionNeSontPasDesDonneesPersonnelles() {
        assertThat(Activite.Champ.values()).extracting(Activite.Champ::nom)
                .allSatisfy(nom -> {
                    assertThat(Champs.personnel(nom)).as(nom).isFalse();
                    assertThat(Champs.RESERVES).doesNotContain(nom);
                    assertThat(nom.toLowerCase(java.util.Locale.ROOT)).doesNotContain("identifiant");
                });
    }

    /** Messages des @LogMetier : textes fixes, jamais une valeur insérée. */
    @Test
    void lesMessagesSontDesTextesFixes() throws ClassNotFoundException {
        List<String> messages = classesDeLApplication().stream()
                .flatMap(classe -> Arrays.stream(classe.getDeclaredMethods()))
                .map(methode -> methode.getAnnotation(LogMetier.class))
                .filter(java.util.Objects::nonNull)
                .flatMap(logMetier -> java.util.stream.Stream.of(logMetier.message(), logMetier.messageEchec()))
                .filter(message -> !message.isEmpty())
                .toList();

        assertThat(messages).isNotEmpty().allSatisfy(message -> assertThat(message).doesNotContain("{", "%", "+"));
    }

    /** CU-543 scénario 2 : chaque action de la liste des règles a sa ligne, avec le message du ticket. */
    @Test
    void chaqueActionDuTicketASaLigne() throws java.io.IOException {
        String code;
        try (var fichiers = java.nio.file.Files.walk(java.nio.file.Path.of("src", "main", "java"))) {
            code = fichiers.filter(chemin -> chemin.toString().endsWith(".java"))
                    .map(chemin -> {
                        try {
                            return java.nio.file.Files.readString(chemin);
                        } catch (java.io.IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    })
                    .collect(java.util.stream.Collectors.joining("\n"));
        }

        assertThat(List.of("connexion réussie", "connexion refusée", "compte ouvert", "bénéficiaire ajouté",
                "bénéficiaire supprimé", "virement émis", "virement reçu", "Livret A ouvert", "contrat souscrit",
                "souscription en attente", "versement signé", "versement remboursé", "mode de gestion changé",
                "profil validé", "profil à revalider", "situation fiscale mise à jour", "catalogue chargé",
                "ordres exécutés", "positions calculées"))
                .allSatisfy(message -> assertThat(code).as(message).contains("\"" + message + "\""));
    }
}
