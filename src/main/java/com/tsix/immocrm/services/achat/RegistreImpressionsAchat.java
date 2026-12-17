package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.domain.achat.NatureDocumentAchat;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto;
import com.tsix.immocrm.services.achat.RequetesDocumentsAchat.LigneReglementImprime;
import com.tsix.immocrm.services.achat.document.PaiementApprouvePdfRenderer;
import com.tsix.immocrm.services.achat.document.PaiementApprouvePdfRenderer.Modele;
import com.tsix.immocrm.services.achat.document.SuiviCommandePdfRenderer;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** États imprimables par nature de pièce, dans l'ordre OMRAN (FEATURE-imp1-impression-factures.md R3). */
@Component
class RegistreImpressionsAchat {

    static final String FICHE = "fiche";
    static final String LIBELLE_FICHE = "FICHE";
    private static final String DROIT_COMMANDE = "Yes.Buy.Front.Order.OrderList.toolPrint";
    private static final String GROUPEE = "fiche-lignes-groupees";
    private static final String LIBELLE_GROUPEE = "FICHE AVEC LIGNES GROUPEES";
    private static final Function<DocumentAchatDetailDto, List<String>> DROITS_LIVRAISON =
            droitsSelonLot("Yes.Buy.Front.Delivery.DeliveryList.toolPrint");
    private static final Function<DocumentAchatDetailDto, List<String>> DROITS_DEVIS =
            droitsSelonLot("Yes.Buy.Front.Quote.QuoteList.toolPrint");

    private final Map<String, List<EtatImpression<DocumentAchatDetailDto>>> etats;

    RegistreImpressionsAchat(RequetesDocumentsAchat requetes, PaiementApprouvePdfRenderer renderer,
                             RequetesSuiviCommande suivi, SuiviCommandePdfRenderer renduSuivi,
                             CumulLivraisonService cumul) {
        Function<UUID, List<LigneReglementImprime>> facture = requetes::reglementsPaiementApprouve;
        Function<UUID, List<LigneReglementImprime>> piece = requetes::reglementsPiece;
        Function<UUID, List<LigneReglementImprime>> sansReglement = id -> List.of();
        etats = Map.of(
                NatureDocumentAchat.ORDER.name(), List.of(
                        new EtatImpression<>(FICHE, LIBELLE_FICHE, DROIT_COMMANDE,
                                rendu(renderer, Modele.FICHE_COMMANDE, sansReglement)),
                        new EtatImpression<>(GROUPEE, LIBELLE_GROUPEE, DROIT_COMMANDE,
                                rendu(renderer, Modele.FICHE_COMMANDE_GROUPEE, sansReglement)),
                        new EtatImpression<>("suivi", "SUIVI DU BON DE COMMANDE", DROIT_COMMANDE,
                                fiche -> renduSuivi.rendre(fiche.document(), suivi.cumul(fiche.document().id()),
                                        suivi.livraisons(fiche.document().id())))),
                NatureDocumentAchat.INVOICE.name(), List.of(
                        new EtatImpression<>(FICHE, LIBELLE_FICHE, PaiementApprouveService.DROIT_IMPRESSION,
                                rendu(renderer, Modele.FICHE_FACTURE, facture)),
                        new EtatImpression<>("virement", "VIREMENT", PaiementApprouveService.DROIT_IMPRESSION,
                                rendu(renderer, Modele.VIREMENT, facture))),
                NatureDocumentAchat.REFUND.name(), List.of(new EtatImpression<>(FICHE, LIBELLE_FICHE,
                        "Yes.Stl.Front.Debit.RefundList.toolPrint", rendu(renderer, Modele.FICHE_AVOIR, piece))),
                NatureDocumentAchat.DOCUMENT_TO_PAY.name(), List.of(new EtatImpression<>(FICHE, LIBELLE_FICHE,
                        "Yes.Stl.Front.Debit.DocumentToPayList.toolPrint", rendu(renderer, Modele.FICHE_A_PAYER, piece))),
                NatureDocumentAchat.DELIVRY.name(), List.of(
                        new EtatImpression<>(FICHE, LIBELLE_FICHE, DROITS_LIVRAISON,
                                fiche -> renderer.rendre(fiche, cumul.cumul(fiche))),
                        new EtatImpression<>(GROUPEE, LIBELLE_GROUPEE, DROITS_LIVRAISON,
                                rendu(renderer, Modele.FICHE_LIVRAISON_GROUPEE, sansReglement))),
                NatureDocumentAchat.QUOTE.name(), List.of(
                        new EtatImpression<>(FICHE, LIBELLE_FICHE, DROITS_DEVIS,
                                rendu(renderer, Modele.FICHE_DEVIS, sansReglement)),
                        new EtatImpression<>(GROUPEE, LIBELLE_GROUPEE, DROITS_DEVIS,
                                rendu(renderer, Modele.FICHE_DEVIS_GROUPEE, sansReglement))));
    }

    // Une pièce sur lot s'imprime aussi avec le droit du suivi des lots (FEATURE-imp4b déc. 2, imp5a déc. 3).
    private static Function<DocumentAchatDetailDto, List<String>> droitsSelonLot(String droit) {
        return fiche -> fiche.document().lotId() == null ? List.of(droit)
                : List.of(droit, "Yes.Prj.Front.Market.MarketMonitoringList.toolPrint");
    }

    private static Function<DocumentAchatDetailDto, byte[]> rendu(PaiementApprouvePdfRenderer renderer, Modele modele,
                                                                  Function<UUID, List<LigneReglementImprime>> reglements) {
        return fiche -> renderer.rendre(modele, fiche, reglements.apply(fiche.document().id()));
    }

    /** États de la nature (nom d'enum de {@link NatureDocumentAchat}) ; vide pour une nature sans impression. */
    List<EtatImpression<DocumentAchatDetailDto>> etats(String nature) {
        return etats.getOrDefault(nature, List.of());
    }
}
