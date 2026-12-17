package com.tsix.immocrm.services.achat.demandes;

import com.tsix.immocrm.domain.achat.MontantsPieceAchat;
import com.tsix.immocrm.dto.achat.demandes.BonCommandeDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.DemandeAchatFiche;
import com.tsix.immocrm.dto.achat.demandes.FournisseurDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.ModaliteDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.OffreDemandeAchat;
import com.tsix.immocrm.entities.buy.BuySelectionGroup;
import com.tsix.immocrm.entities.buy.BuySelectionLine;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Données des 9 états imprimables d'une DIA. {@code estimation} = Σ du bordereau, sinon PriceEstimatedHT/TTC (tva null).
 * {@code etatsMasques} = codes AdmReportData liés à l'entité mais pas au statut courant.
 */
public record ImpressionDia(DemandeAchatFiche fiche, List<FournisseurDemandeAchat> fournisseurs,
                            List<OffreDemandeAchat> offres, List<ModaliteDemandeAchat> modalites,
                            List<BonCommandeDemandeAchat> bonsCommande, List<BuySelectionLine> lignes,
                            MontantsPieceAchat.Totaux estimation, Set<String> etatsMasques,
                            List<BuySelectionGroup> groupes, List<Approvisionnement> approvisionnements,
                            Lettres lettres) {

    public boolean propose(String codeEtat) {
        return !etatsMasques.contains(codeEtat);
    }

    /** Montants d'une ligne du bordereau : seule source du Total HT d'une ligne, de l'estimation et des totaux de groupe. */
    public static MontantsPieceAchat.Ligne montants(BuySelectionLine l) {
        return new MontantsPieceAchat.Ligne(l.getQuantity(), Objects.requireNonNullElse(l.getUnitPriceHT(), BigDecimal.ZERO),
                null, l.getFodecRatio(), l.getVatRatio());
    }

    /** Ligne d'approvisionnement du bordereau (BuySelectionStockLine) ; TVA en fraction. */
    public record Approvisionnement(Integer ordre, String code, String description, String unite, BigDecimal tva,
                                    BigDecimal prixUnitaireHT) {
    }

    /** Titre (AdmTierTitle) et nom d'un tiers ; chaînes vides si absent. */
    public record Personne(String titre, String nom) {
    }

    /** Fournisseur consulté (BuySelectionSupplier ⨝ CfgTier), écarté compris, dans l'ordre de la présélection. */
    public record Destinataire(String fournisseur, String fax, String email, Personne contact) {
    }

    /**
     * Données des LETTRES DE CONSULTATION : société du projet (CfgCompany), dates avec heure de la DIA, champs spécifiques
     * (Name → Value) du projet et de la DIA, vides si les tables AdmSpecificField* manquent.
     */
    public record Lettres(String societe, String adresse, String telephone, String fax, Personne directeurGeneral,
                          Personne responsableTechnique, String emailResponsableTechnique, LocalDateTime retraitDossier,
                          LocalDateTime remiseOffres, List<Destinataire> destinataires, Map<String, String> champsProjet,
                          Map<String, String> champsDia) {
    }
}
