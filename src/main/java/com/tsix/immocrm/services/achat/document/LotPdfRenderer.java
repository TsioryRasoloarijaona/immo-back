package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.services.projet.ImpressionLot;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.PageSize;
import org.springframework.stereotype.Component;

import java.time.Clock;

import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.TITRE;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Rendus PDF d'un lot : comparatif, état des paiements (FEATURE-imp6-impression-lots.md 6a). */
@Component
public class LotPdfRenderer {

    private final Clock horloge;

    public LotPdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    // Titre imprimé repris d'OMRAN tel quel (décision 6 du spec).
    public byte[] comparatif(ImpressionLot lot) {
        return rendre("BORDEREAU DES PRIX", lot);
    }

    public byte[] etatPaiements(ImpressionLot lot) {
        return rendre("ETAT DES PAIEMENTS", lot);
    }

    private byte[] rendre(String titre, ImpressionLot lot) {
        return MiseEnPagePdf.rendre(PageSize.A4.rotate(), MiseEnPagePdf.editeLe(horloge), doc -> {
            ajouter(doc, paragraphe(titre, TITRE));
            ajouter(doc, paragraphe("CODE LOT : " + texte(lot.code()), NORMAL));
            ajouter(doc, paragraphe("LOT : " + texte(lot.description()), NORMAL));
        });
    }
}
