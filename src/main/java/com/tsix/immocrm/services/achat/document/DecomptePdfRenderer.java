package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.services.projet.ImpressionDecompte;
import org.springframework.stereotype.Component;

/** Rendus PDF d'un décompte : fiche, cumul HT par groupe, comparatif (FEATURE-imp3-impression-decomptes.md R4). */
@Component
public class DecomptePdfRenderer {

    public byte[] fiche(ImpressionDecompte d) {
        throw new UnsupportedOperationException();
    }

    public byte[] cumulGroupes(ImpressionDecompte d) {
        throw new UnsupportedOperationException();
    }

    public byte[] comparatif(ImpressionDecompte d) {
        throw new UnsupportedOperationException();
    }
}
