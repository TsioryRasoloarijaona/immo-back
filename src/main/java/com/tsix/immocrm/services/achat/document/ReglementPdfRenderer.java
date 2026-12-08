package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.dto.tresorerie.DecaissementFicheDto;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.PageSize;
import org.springframework.stereotype.Component;

/** Rendus PDF d'un décaissement (FEATURE-imp2-impression-reglements.md R3). */
@Component
public class ReglementPdfRenderer {

    public byte[] fiche(DecaissementFicheDto fiche) {
        return titre("FICHE DE DÉCAISSEMENT", fiche);
    }

    public byte[] pieceReglement(DecaissementFicheDto fiche) {
        return titre("PIÈCE DE RÈGLEMENT", fiche);
    }

    public byte[] recu(DecaissementFicheDto fiche) {
        return titre("REÇU", fiche);
    }

    public byte[] proposition(DecaissementFicheDto fiche) {
        return titre("PROPOSITION DE PAIEMENT", fiche);
    }

    private static byte[] titre(String libelle, DecaissementFicheDto fiche) {
        return MiseEnPagePdf.rendre(PageSize.A4, document -> MiseEnPagePdf.ajouter(document,
                MiseEnPagePdf.paragraphe(libelle + " N° " + fiche.saisie().reference(), MiseEnPagePdf.TITRE)));
    }
}
