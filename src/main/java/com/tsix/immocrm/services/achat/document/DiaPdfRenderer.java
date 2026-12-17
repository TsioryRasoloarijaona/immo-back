package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.services.achat.demandes.ImpressionDia;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.PageSize;
import org.springframework.stereotype.Component;

import java.time.Clock;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.titre;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Rendus PDF des 4 états d'une DIA (FEATURE-imp5b-impression-dia.md). */
@Component
public class DiaPdfRenderer {

    private final Clock horloge;

    public DiaPdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    public byte[] fiche(ImpressionDia d) {
        return rendre(d, "FICHE");
    }

    public byte[] comparaison(ImpressionDia d) {
        return rendre(d, "COMPARAISON");
    }

    public byte[] ouverturePlis(ImpressionDia d) {
        return rendre(d, "TABLEAU D'OUVERTURE DES PLIS");
    }

    public byte[] choixFournisseur(ImpressionDia d) {
        return rendre(d, "CHOIX DU FOURNISSEUR");
    }

    private byte[] rendre(ImpressionDia d, String libelle) {
        return MiseEnPagePdf.rendre(PageSize.A4, MiseEnPagePdf.editeLe(horloge), doc -> {
            titre(doc, libelle);
            ajouter(doc, paragraphe(texte(d.fiche().code()), NORMAL));
        });
    }
}
