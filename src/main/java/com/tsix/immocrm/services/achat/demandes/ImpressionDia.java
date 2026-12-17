package com.tsix.immocrm.services.achat.demandes;

import com.tsix.immocrm.domain.achat.MontantsPieceAchat;
import com.tsix.immocrm.dto.achat.demandes.BonCommandeDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.DemandeAchatFiche;
import com.tsix.immocrm.dto.achat.demandes.FournisseurDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.ModaliteDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.OffreDemandeAchat;
import com.tsix.immocrm.entities.buy.BuySelectionLine;

import java.util.List;
import java.util.Set;

/**
 * Données des 4 états imprimables d'une DIA. {@code estimation} = Σ du bordereau, sinon PriceEstimatedHT/TTC (tva null).
 * {@code etatsMasques} = codes AdmReportData liés à l'entité mais pas au statut courant.
 */
public record ImpressionDia(DemandeAchatFiche fiche, List<FournisseurDemandeAchat> fournisseurs,
                            List<OffreDemandeAchat> offres, List<ModaliteDemandeAchat> modalites,
                            List<BonCommandeDemandeAchat> bonsCommande, List<BuySelectionLine> lignes,
                            MontantsPieceAchat.Totaux estimation, Set<String> etatsMasques) {

    public boolean propose(String codeEtat) {
        return !etatsMasques.contains(codeEtat);
    }
}
