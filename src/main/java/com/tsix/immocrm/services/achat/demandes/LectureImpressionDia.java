package com.tsix.immocrm.services.achat.demandes;

import com.tsix.immocrm.domain.achat.MontantsPieceAchat;
import com.tsix.immocrm.dto.achat.demandes.DemandeAchatFiche;
import com.tsix.immocrm.entities.buy.BuySelectionGroup;
import com.tsix.immocrm.entities.buy.BuySelectionLine;
import com.tsix.immocrm.services.achat.EtatsProposesOmran;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia.Approvisionnement;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.tsix.immocrm.services.projet.travaux.ValeursNatives.decimal;
import static com.tsix.immocrm.services.projet.travaux.ValeursNatives.entier;

/** Lecture unique des données d'impression d'une DIA (404 si invisible). */
@Component
public class LectureImpressionDia {

    // BuySelectionGroup absente et BuySelectionStockLine réduite à 3 colonnes dans yesRemsTest local.
    private static final String TABLES_BORDEREAU = "SELECT CASE WHEN OBJECT_ID('dbo.BuySelectionGroup','U') IS NULL THEN 0 ELSE 1 END,"
            + " CASE WHEN COL_LENGTH('dbo.BuySelectionStockLine','Code') IS NULL THEN 0 ELSE 1 END";
    private static final String APPROVISIONNEMENTS = "SELECT Sorting, Code, Description, Unity, VatRatio, UnitPriceHT"
            + " FROM BuySelectionStockLine WHERE BuySelectionId = :id ORDER BY Sorting ASC, Code ASC";

    private final EntityManager em;
    private final DemandesAchatService demandes;
    private final OffresDemandeAchat offres;
    private final PreselectionDemandeAchat preselection;
    private final BordereauDemandeAchat bordereau;
    private final LectureLettresDia lettres;
    private final EtatsProposesOmran etatsProposes;

    LectureImpressionDia(EntityManager em, DemandesAchatService demandes, OffresDemandeAchat offres,
                         PreselectionDemandeAchat preselection, BordereauDemandeAchat bordereau, LectureLettresDia lettres,
                         EtatsProposesOmran etatsProposes) {
        this.em = em;
        this.etatsProposes = etatsProposes;
        this.demandes = demandes;
        this.offres = offres;
        this.preselection = preselection;
        this.bordereau = bordereau;
        this.lettres = lettres;
    }

    public ImpressionDia lire(UUID id) {
        DemandeAchatFiche fiche = demandes.visible(id);
        List<BuySelectionLine> lignes = bordereau.lignes(id);
        Object[] presentes = (Object[]) em.createNativeQuery(TABLES_BORDEREAU).getSingleResult();
        List<BuySelectionGroup> groupes = estVrai(presentes[0]) ? bordereau.groupes(id) : List.of();
        List<Approvisionnement> approvisionnements = estVrai(presentes[1]) ? approvisionnements(id) : List.of();
        return new ImpressionDia(fiche, preselection.fournisseurs(id), offres.offres(id, true), preselection.modalites(id),
                offres.bonsCommande(id), lignes, estimation(fiche, lignes), etatsMasques(id, fiche), groupes,
                approvisionnements, lettres.lire(id));
    }

    private List<Approvisionnement> approvisionnements(UUID id) {
        List<?> brut = em.createNativeQuery(APPROVISIONNEMENTS).setParameter("id", id).getResultList();
        return brut.stream().map(o -> (Object[]) o).map(r -> new Approvisionnement(entier(r[0]), (String) r[1], (String) r[2],
                (String) r[3], decimal(r[4]), decimal(r[5]))).toList();
    }

    private static boolean estVrai(Object drapeau) {
        return ((Number) drapeau).intValue() == 1;
    }

    private static MontantsPieceAchat.Totaux estimation(DemandeAchatFiche fiche, List<BuySelectionLine> lignes) {
        MontantsPieceAchat.Totaux totaux = MontantsPieceAchat.totaux(lignes.stream().map(ImpressionDia::montants).toList());
        if (totaux.ht() != null && totaux.ht().signum() != 0) {
            return totaux;
        }
        return new MontantsPieceAchat.Totaux(fiche.prixEstimeHT(), null, fiche.prixEstimeTTC());
    }

    private Set<String> etatsMasques(UUID id, DemandeAchatFiche fiche) {
        List<?> entite = em.createNativeQuery("SELECT StrEntityId FROM BuySelection WHERE PKey = :id")
                .setParameter("id", id).getResultList();
        return etatsProposes.masques(entite.isEmpty() ? null : entite.get(0),
                fiche.statut() == null ? null : fiche.statut().id());
    }
}
