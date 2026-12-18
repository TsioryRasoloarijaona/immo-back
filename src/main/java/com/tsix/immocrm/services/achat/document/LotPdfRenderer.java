package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.services.projet.ImpressionLot;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.PageSize;
import org.openpdf.text.Rectangle;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.titre;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.SECTION;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Rendus PDF d'un lot : comparatif, état des paiements, fiche (FEATURE-imp6-impression-lots.md 6a, 6b-1). */
@Component
public class LotPdfRenderer {

    private final Clock horloge;

    public LotPdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    // Titre imprimé repris d'OMRAN tel quel (décision 6 du spec).
    public byte[] comparatif(ImpressionLot lot) {
        return rendre(PageSize.A4.rotate(), "BORDEREAU DES PRIX", lot, false,
                doc -> DecomptePdfRenderer.chapitres(doc, lot.comparatif().get(), UnaryOperator.identity()));
    }

    public byte[] etatPaiements(ImpressionLot lot) {
        return rendre(PageSize.A4, "ETAT DES PAIEMENTS", lot, true,
                doc -> ajouter(doc, DecomptePdfRenderer.etatPaiements(lot.paiements().get())));
    }

    public byte[] fiche(ImpressionLot lot) {
        return rendre(PageSize.A4.rotate(), "FICHE LOT : " + texte(lot.code()), lot, true,
                doc -> FicheLotPdf.corps(doc, lot.fiche().get()));
    }

    private byte[] rendre(Rectangle page, String titre, ImpressionLot lot, boolean fournisseur, Consumer<Document> corps) {
        return MiseEnPagePdf.rendre(page, MiseEnPagePdf.editeLe(horloge), doc -> {
            ajouter(doc, paragraphe("ENTITE JURIDIQUE : " + texte(lot.societe()), SECTION));
            ajouter(doc, paragraphe("PROJET : " + texte(lot.projet()), NORMAL));
            ajouter(doc, paragraphe("CODE LOT : " + texte(lot.code()), NORMAL));
            ajouter(doc, paragraphe("LOT : " + texte(lot.description()), NORMAL));
            if (fournisseur) {
                ajouter(doc, paragraphe("FOURNISSEUR : " + texte(lot.fournisseur()), NORMAL));
            }
            titre(doc, titre);
            corps.accept(doc);
        });
    }
}
