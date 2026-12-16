package com.example.compteunique.logging;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Map;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.data.repository.Repository;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Méthodes annotées {@link LogMetier}. Service et db : une ligne par appel (layer, method, durationMs, err en cas
 * d'échec, puis les champs approuvés et ceux de l'action en cours, {@link Activite}). Contrôleur : les champs approuvés sont confiés à {@link LogsControleur},
 * qui écrit la ligne une fois le code HTTP connu.
 */
@Aspect
@Component
// CU-543 : autour de la transaction (@Transactional), pour n'écrire « contrat souscrit » qu'une fois l'action
// enregistrée en base ; un échec à l'enregistrement donne la ligne d'échec.
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LogsMetierAspect {

    /** Au-delà, un appel db est écrit en warn (visible même avec LOG_LEVEL=warn). */
    static final long SEUIL_DB_LENT_MS = 200;
    private static final String APPEL_TERMINE = " call completed";
    static final String ATTRIBUT_CHAMPS = LogsMetierAspect.class.getName() + ".champs";

    private static final Logger log = LoggerFactory.getLogger(LogsMetierAspect.class);

    /**
     * TECH-18 : journal des lignes de succès toujours visibles ({@link Activite#toujoursVisible()}), réglé au niveau info
     * quel que soit LOG_LEVEL (application.yaml). Seule ligne concernée : « catalogue chargé ».
     */
    static final String TOUJOURS_VISIBLE = "com.example.compteunique.logging.LignesToujoursVisibles";

    private static final Logger toujoursVisible = LoggerFactory.getLogger(TOUJOURS_VISIBLE);

    @Around("@annotation(com.example.compteunique.logging.LogMetier)")
    public Object journaliser(ProceedingJoinPoint point) throws Throwable {
        Object cible = point.getTarget();
        Method methode = methodeAnnotee(((MethodSignature) point.getSignature()).getMethod(), cible);
        LogMetier logMetier = methode.getAnnotation(LogMetier.class);
        String[] champs = logMetier == null ? new String[0] : logMetier.champs();

        if (AnnotatedElementUtils.hasAnnotation(AopUtils.getTargetClass(cible), RestController.class)) {
            return confierAuControleur(point, methode, champs);
        }
        String couche = cible instanceof Repository<?, ?> ? "db" : "service";
        String nom = methode.getDeclaringClass().getSimpleName() + "." + methode.getName();

        long debut = System.nanoTime();
        Activite.Ligne activite = Activite.ouvrir();
        try {
            Object resultat = executer(point, couche);
            ecrire(new Appel(couche, nom, debut, logMetier), null, activite,
                    Champs.extraire(champs, methode, point.getArgs(), resultat, true));
            return resultat;
        } catch (Throwable erreur) {
            ecrire(new Appel(couche, nom, debut, logMetier), erreur, activite,
                    Champs.extraire(champs, methode, point.getArgs(), null, false));
            throw erreur;
        } finally {
            Activite.fermer(activite);
        }
    }

    /**
     * Exécute la méthode avec la couche dans le contexte MDC : les logs écrits pendant l'appel (ex. l'erreur
     * « journal de sécurité indisponible ») gardent leur champ layer, sans quoi Alloy les jetterait.
     */
    private static Object executer(ProceedingJoinPoint point, String couche) throws Throwable {
        ContexteMdc pendant = ContexteMdc.ouvrir().avec("layer", couche);
        try (pendant) {
            return point.proceed();
        }
    }

    /** Un appel journalisé : couche, nom de la méthode, début (nanosecondes) et son annotation (messages). */
    private record Appel(String couche, String nom, long debut, LogMetier logMetier) {

        /** Message métier de l'annotation, ou le message générique s'il est vide (ou sans annotation). */
        String message(boolean echec, String generique) {
            if (logMetier == null) {
                return generique;
            }
            String metier = echec ? logMetier.messageEchec() : logMetier.message();
            return metier.isBlank() ? generique : metier;
        }
    }

    /**
     * Méthode qui porte l'annotation : celle de la classe pour un service appelé par son interface, celle de
     * l'interface pour un repository Spring Data (sa classe d'implémentation ne la déclare pas).
     */
    private static Method methodeAnnotee(Method appelee, Object cible) {
        Method specifique = AopUtils.getMostSpecificMethod(appelee, AopUtils.getTargetClass(cible));
        return specifique.isAnnotationPresent(LogMetier.class) ? specifique : appelee;
    }

    private Object confierAuControleur(ProceedingJoinPoint point, Method methode, String[] champs) throws Throwable {
        try {
            Object resultat = point.proceed();
            memoriser(Champs.extraire(champs, methode, point.getArgs(), resultat, true));
            return resultat;
        } catch (Throwable erreur) {
            memoriser(Champs.extraire(champs, methode, point.getArgs(), null, false));
            throw erreur;
        }
    }

    private static void memoriser(Map<String, String> valeurs) {
        RequestAttributes requete = RequestContextHolder.getRequestAttributes();
        if (requete != null) {
            requete.setAttribute(ATTRIBUT_CHAMPS, valeurs, RequestAttributes.SCOPE_REQUEST);
        }
    }

    /**
     * CU-543 (PO 10/12/2026) : échec technique (exception imprévue, service indisponible) ou refus métier. Erreur de
     * Java, de Spring ou de la base : technique ; erreur de l'application : refus, sauf si elle se déclare technique.
     */
    static boolean technique(Throwable erreur) {
        if (erreur instanceof NatureEchec nature) {
            return nature.technique();
        }
        return !erreur.getClass().getName().startsWith(FiltreApplication.PAQUET_APPLICATION);
    }

    /** « versement refusé » → « versement en échec » : « refusé » est réservé aux refus métier. */
    static String enEchec(String messageEchec) {
        return messageEchec.replaceFirst(" refusée?s?$", " en échec");
    }

    private static void ecrire(Appel appel, Throwable erreur, Activite.Ligne activite, Map<String, String> valeurs) {
        String couche = appel.couche();
        long dureeMs = Duration.ofNanos(System.nanoTime() - appel.debut()).toMillis();
        ContexteMdc contexte = ContexteMdc.ouvrir()
                .avec("layer", couche)
                .avec("method", appel.nom())
                .avec("durationMs", String.valueOf(dureeMs))
                .avec(valeurs)
                .avec(activite.champs());
        if (erreur != null) {
            contexte.avec("err", erreur.getClass().getSimpleName());
        }
        try (contexte) {
            if (erreur != null) {
                String echec = appel.message(true, couche + " call failed");
                log.warn("{}", technique(erreur) ? enEchec(echec) : echec);
            } else if (activite.sansLigne()) {
                log.debug("{}", appel.message(false, couche + APPEL_TERMINE));
            } else if (activite.refus()) {
                log.warn("{}", activite.message());
            } else if (activite.message() != null) {
                // Résultat donné par la méthode (CU-543), ex. « souscription en attente ».
                log.info("{}", activite.message());
            } else if ("db".equals(couche) && dureeMs >= SEUIL_DB_LENT_MS) {
                log.warn("slow db call");
            } else if (activite.toujoursVisible()) {
                toujoursVisible.info("{}", appel.message(false, couche + APPEL_TERMINE));
            } else {
                log.info("{}", appel.message(false, couche + APPEL_TERMINE));
            }
        }
    }
}
