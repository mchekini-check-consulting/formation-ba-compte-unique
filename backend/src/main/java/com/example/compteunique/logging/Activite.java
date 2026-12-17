package com.example.compteunique.logging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * CU-543 (US-LOG-04) : informations de la ligne métier de l'action en cours, c'est-à-dire de la méthode annotée
 * {@link LogMetier} qui s'exécute. La méthode les donne pendant son exécution ({@code Activite.cliente(...)}) ;
 * {@link LogsMetierAspect} les écrit sur sa ligne, une fois l'action terminée.
 *
 * <p>Liste fermée de champs ({@link Champ}), valeurs typées : un identifiant interne (UUID), un numéro de contrat,
 * un code (lettres majuscules, chiffres, tirets), un montant, une date, un nombre. Aucune donnée personnelle ne
 * peut y entrer (nom, prénom, e-mail, téléphone, adresse, IBAN, mot de passe, code SMS, jeton, adresse IP).
 * Hors d'une méthode {@link LogMetier} (tests unitaires, appel interne), les appels sont sans effet.
 */
public final class Activite {

    /** Champs autorisés sur une ligne d'action, et leur nom dans Grafana. */
    public enum Champ {
        CLIENTE("cliente"), CONTRAT("contrat"), PRODUIT("produit"), MONTANT("montant"), MOTIF("motif"),
        PROFIL("profil"), ANCIEN_MODE("ancienMode"), NOUVEAU_MODE("nouveauMode"), DATE("date"), NOMBRE("nombre"),
        REJETES("rejetes"), MONTANT_TOTAL("montantTotal"), METHODE("methode"), ANNEE("annee");

        private final String nomDansGrafana;

        Champ(String nom) {
            this.nomDansGrafana = nom;
        }

        public String nom() {
            return nomDansGrafana;
        }
    }

    /** Valeur écrite quand un code ou un numéro n'a pas la forme attendue : rien d'autre n'entre dans les logs. */
    static final String INVALIDE = "invalide";

    private static final Pattern FORMAT_CODE = Pattern.compile("[A-Za-z0-9_-]{1,40}");
    private static final ThreadLocal<Deque<Ligne>> EN_COURS = ThreadLocal.withInitial(ArrayDeque::new);
    private static final Logger log = LoggerFactory.getLogger(Activite.class);

    private Activite() {
    }

    /** Ligne de l'action en cours : champs, et message de résultat s'il remplace celui de l'annotation. */
    static final class Ligne {

        private final Map<String, String> valeurs = new LinkedHashMap<>();
        private String messageResultat;
        private boolean estUnRefus;
        private boolean enDebug;
        private boolean toujoursVisible;

        boolean sansLigne() {
            return enDebug;
        }

        Map<String, String> champs() {
            return valeurs;
        }

        String message() {
            return messageResultat;
        }

        boolean refus() {
            return estUnRefus;
        }

        boolean toujoursVisible() {
            return toujoursVisible;
        }
    }

    /** Ouvre la ligne d'une méthode {@link LogMetier} (appelé par l'aspect, à refermer par {@link #fermer}). */
    static Ligne ouvrir() {
        Ligne ligne = new Ligne();
        EN_COURS.get().push(ligne);
        return ligne;
    }

    static void fermer(Ligne ligne) {
        Deque<Ligne> pile = EN_COURS.get();
        pile.remove(ligne);
        if (pile.isEmpty()) {
            EN_COURS.remove();
        }
    }

    /** Identifiant interne de la cliente (clé en base), jamais son identifiant de connexion. */
    public static void cliente(UUID customerId) {
        if (customerId != null) {
            poser(Champ.CLIENTE, customerId.toString());
        }
    }

    public static void contrat(String numeroContrat) {
        if (numeroContrat != null) {
            poser(Champ.CONTRAT, code(numeroContrat));
        }
    }

    public static void produit(Enum<?> produit) {
        if (produit != null) {
            poser(Champ.PRODUIT, produit.name());
        }
    }

    /** Montant en euros, deux décimales. */
    public static void montant(BigDecimal euros) {
        if (euros != null) {
            poser(Champ.MONTANT, euros(euros));
        }
    }

    public static void montantCentimes(long centimes) {
        montant(BigDecimal.valueOf(centimes, 2));
    }

    /** Motif d'un refus ou d'un résultat : un code (ex. PPE, COMPTE_CLOTURE), jamais un texte libre. */
    public static void motif(String code) {
        if (code != null) {
            poser(Champ.MOTIF, code(code));
        }
    }

    /**
     * CU-543 (PO 09/12/2026) : motif d'un refus levé par une exception, posé seulement si l'action n'en a pas déjà un
     * (un motif plus précis posé avant le refus est gardé). null : rien.
     */
    public static void motifSiAbsent(String code) {
        Ligne ligne = EN_COURS.get().peek();
        if (code != null && ligne != null && !ligne.valeurs.containsKey(Champ.MOTIF.nom())) {
            ligne.valeurs.put(Champ.MOTIF.nom(), code(code));
        }
    }

    public static void profil(String code) {
        if (code != null) {
            poser(Champ.PROFIL, code(code));
        }
    }

    public static void modes(Enum<?> ancien, Enum<?> nouveau) {
        poser(Champ.ANCIEN_MODE, ancien == null ? "aucun" : ancien.name());
        if (nouveau != null) {
            poser(Champ.NOUVEAU_MODE, nouveau.name());
        }
    }

    public static void date(LocalDate date) {
        if (date != null) {
            poser(Champ.DATE, date.toString());
        }
    }

    public static void nombre(long nombre) {
        poser(Champ.NOMBRE, String.valueOf(nombre));
    }

    /** CU-545 : méthode de lecture d'un document (code, ex. TEXTE, OCR). */
    public static void methode(String code) {
        if (code != null) {
            poser(Champ.METHODE, code(code));
        }
    }

    public static void annee(int annee) {
        poser(Champ.ANNEE, String.valueOf(annee));
    }

    public static void rejetes(long nombre) {
        poser(Champ.REJETES, String.valueOf(nombre));
    }

    public static void montantTotal(BigDecimal euros) {
        if (euros != null) {
            poser(Champ.MONTANT_TOTAL, euros(euros));
        }
    }

    /**
     * Résultat de l'action différent du message de l'annotation (ex. « souscription en attente »). Toujours un
     * texte fixe, jamais une donnée.
     */
    public static void resultat(String message) {
        Ligne ligne = EN_COURS.get().peek();
        if (ligne != null) {
            ligne.messageResultat = message;
        }
    }

    /** Rien à dire sur cet appel (ex. le contrôle PPE laisse passer) : la ligne est écrite au niveau debug. */
    public static void sansLigne() {
        Ligne ligne = EN_COURS.get().peek();
        if (ligne != null) {
            ligne.enDebug = true;
        }
    }

    /**
     * TECH-18 (décision PO du 16/12/2026) : la ligne de succès de l'action en cours reste au niveau info dans tous les
     * environnements, même quand LOG_LEVEL vaut warn (production), par le journal {@link LogsMetierAspect#TOUJOURS_VISIBLE}.
     * Seule exception de l'application : « catalogue chargé » du batch catalogue (une ligne par jour, sans donnée
     * personnelle), que la règle Grafana de 3 h attend.
     */
    public static void toujoursVisible() {
        Ligne ligne = EN_COURS.get().peek();
        if (ligne != null) {
            ligne.toujoursVisible = true;
        }
    }

    /** Refus métier sans erreur (ex. virement renvoyé) : la ligne est écrite au niveau warn, avec son motif. */
    public static void refus(String message, String motifCode) {
        resultat(message);
        motif(motifCode);
        Ligne ligne = EN_COURS.get().peek();
        if (ligne != null) {
            ligne.estUnRefus = true;
        }
    }

    /**
     * Ligne d'une autre cliente touchée par l'action en cours (ex. « virement reçu » par la bénéficiaire d'un
     * virement interne), écrite au niveau info une fois la transaction enregistrée, dans la couche service.
     */
    public static void autreCliente(String methode, String message, UUID customerId, long montantCentimes) {
        ecrireApresEnregistrement(methode, message, Map.of(Champ.CLIENTE, String.valueOf(customerId),
                Champ.MONTANT, euros(BigDecimal.valueOf(montantCentimes, 2))));
    }

    /**
     * Ligne d'un changement qui n'est pas une action de la cliente (ex. « profil à revalider », décidé par la date de
     * revalidation), écrite au niveau info une fois la transaction enregistrée.
     */
    public static void changement(String methode, String message, UUID customerId) {
        ecrireApresEnregistrement(methode, message, Map.of(Champ.CLIENTE, String.valueOf(customerId)));
    }

    /**
     * Ligne d'un traitement de la chaîne de nuit déclenché au fil des événements (ex. « positions calculées » : date
     * et nombre de contrats), écrite au niveau info une fois la transaction enregistrée.
     */
    public static void traitement(String methode, String message, LocalDate date, long nombre) {
        ecrireApresEnregistrement(methode, message, Map.of(Champ.DATE, date.toString(),
                Champ.NOMBRE, String.valueOf(nombre)));
    }

    /**
     * TECH-18 : ligne d'une étape de la chaîne de nuit (relance, rattrapage, contrôle), au niveau donné (info, warn ou
     * error), avec la date concernée et son motif (code), écrite tout de suite dans la couche service : une alerte reste
     * visible même si la transaction est ensuite annulée.
     */
    public static void etapeNuit(String methode, Level niveau, String message, LocalDate date, String motifCode) {
        ContexteMdc contexte = ContexteMdc.ouvrir()
                .avec("layer", "service")
                .avec("method", methode)
                .avec(Champ.DATE.nom(), date.toString())
                .avec(Champ.MOTIF.nom(), code(motifCode));
        try (contexte) {
            log.atLevel(niveau).log("{}", message);
        }
    }

    private static void ecrireApresEnregistrement(String methode, String message, Map<Champ, String> champs) {
        Runnable ecriture = () -> {
            ContexteMdc contexte = ContexteMdc.ouvrir()
                    .avec("layer", "service")
                    .avec("method", methode);
            champs.forEach((champ, valeur) -> contexte.avec(champ.nom(), valeur));
            try (contexte) {
                log.info("{}", message);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    ecriture.run();
                }
            });
        } else {
            ecriture.run();
        }
    }

    private static void poser(Champ champ, String valeur) {
        Ligne ligne = EN_COURS.get().peek();
        if (ligne != null) {
            ligne.valeurs.put(champ.nom(), valeur);
        }
    }

    static String code(String valeur) {
        return FORMAT_CODE.matcher(valeur).matches() ? valeur : INVALIDE;
    }

    private static String euros(BigDecimal euros) {
        return euros.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
