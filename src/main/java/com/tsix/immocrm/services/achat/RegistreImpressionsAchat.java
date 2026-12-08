package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.domain.achat.NatureDocumentAchat;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto;
import com.tsix.immocrm.services.achat.RequetesDocumentsAchat.LigneReglementImprime;
import com.tsix.immocrm.services.achat.document.PaiementApprouvePdfRenderer;
import com.tsix.immocrm.services.achat.document.PaiementApprouvePdfRenderer.Modele;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** États imprimables par nature de pièce, dans l'ordre OMRAN (FEATURE-imp1-impression-factures.md R3). */
@Component
class RegistreImpressionsAchat {

    /** État OMRAN : code Arpent, libellé, droit {@code toolPrint} de la liste de la nature, rendu PDF. */
    record EtatImpression(String code, String libelle, String droit, Function<DocumentAchatDetailDto, byte[]> rendu) {
    }

    private static final String FICHE = "fiche";
    private static final String LIBELLE_FICHE = "FICHE";

    private final Map<String, List<EtatImpression>> etats;

    RegistreImpressionsAchat(RequetesDocumentsAchat requetes, PaiementApprouvePdfRenderer renderer) {
        Function<UUID, List<LigneReglementImprime>> facture = requetes::reglementsPaiementApprouve;
        Function<UUID, List<LigneReglementImprime>> piece = requetes::reglementsPiece;
        etats = Map.of(
                NatureDocumentAchat.INVOICE.name(), List.of(
                        new EtatImpression(FICHE, LIBELLE_FICHE, PaiementApprouveService.DROIT_IMPRESSION,
                                rendu(renderer, Modele.FICHE_FACTURE, facture)),
                        new EtatImpression("virement", "VIREMENT", PaiementApprouveService.DROIT_IMPRESSION,
                                rendu(renderer, Modele.VIREMENT, facture))),
                NatureDocumentAchat.REFUND.name(), List.of(new EtatImpression(FICHE, LIBELLE_FICHE,
                        "Yes.Stl.Front.Debit.RefundList.toolPrint", rendu(renderer, Modele.FICHE_AVOIR, piece))),
                NatureDocumentAchat.DOCUMENT_TO_PAY.name(), List.of(new EtatImpression(FICHE, LIBELLE_FICHE,
                        "Yes.Stl.Front.Debit.DocumentToPayList.toolPrint", rendu(renderer, Modele.FICHE_A_PAYER, piece))));
    }

    private static Function<DocumentAchatDetailDto, byte[]> rendu(PaiementApprouvePdfRenderer renderer, Modele modele,
                                                                  Function<UUID, List<LigneReglementImprime>> reglements) {
        return fiche -> renderer.rendre(modele, fiche, reglements.apply(fiche.document().id()));
    }

    /** États de la nature (nom d'enum de {@link NatureDocumentAchat}) ; vide pour une nature sans impression. */
    List<EtatImpression> etats(String nature) {
        return etats.getOrDefault(nature, List.of());
    }
}
