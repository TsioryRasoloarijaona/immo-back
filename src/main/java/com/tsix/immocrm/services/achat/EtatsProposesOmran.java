package com.tsix.immocrm.services.achat;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Paramétrage OMRAN des états par statut (StrReport / StrStatusReport) : un état lié à l'entité de l'objet n'est
 * proposé que s'il est aussi lié au statut courant ; un état non lié à l'entité reste proposé.
 */
@Component
public class EtatsProposesOmran {

    // Tables absentes de certaines bases (créées par les seuls tests de liste) : sans elles, tous les états sont proposés.
    private static final String TABLES_PRESENTES = "SELECT CASE WHEN OBJECT_ID('dbo.StrReport','U') IS NULL"
            + " OR OBJECT_ID('dbo.StrStatusReport','U') IS NULL OR OBJECT_ID('dbo.AdmReportData','U') IS NULL THEN 0 ELSE 1 END";
    private static final String ETATS_MASQUES = "SELECT DISTINCT a.Code FROM StrReport sr JOIN AdmReportData a ON a.PKey = sr.AdmReportId"
            + " WHERE sr.StrConfigEntityId = :entite AND a.Code IS NOT NULL AND NOT EXISTS (SELECT 1 FROM StrReport s2"
            + " JOIN StrStatusReport ssr ON ssr.StrReportId = s2.PKey WHERE s2.AdmReportId = sr.AdmReportId"
            + " AND s2.StrConfigEntityId = :entite AND ssr.StrStatusId = :statut)";

    private final EntityManager em;

    EtatsProposesOmran(EntityManager em) {
        this.em = em;
    }

    /** Codes AdmReportData masqués pour un objet d'entité {@code entite} (StrEntityId) au statut {@code statut}. */
    public Set<String> masques(Object entite, UUID statut) {
        if (entite == null) {
            return Set.of();
        }
        Number presentes = (Number) em.createNativeQuery(TABLES_PRESENTES).getSingleResult();
        if (presentes.intValue() == 0) {
            return Set.of();
        }
        // Paramètre null non typé refusé en SQL natif : l'UUID nul ne correspond à aucun statut.
        UUID filtre = statut == null ? new UUID(0, 0) : statut;
        List<?> codes = em.createNativeQuery(ETATS_MASQUES)
                .setParameter("entite", entite).setParameter("statut", filtre).getResultList();
        Set<String> masques = new HashSet<>();
        codes.forEach(code -> masques.add((String) code));
        return masques;
    }
}
