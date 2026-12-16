package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.projet.CumulsDecompte;
import com.tsix.immocrm.domain.projet.CumulsDecompte.Montant;
import com.tsix.immocrm.dto.projet.DecompteListItemDto;
import com.tsix.immocrm.services.projet.ImpressionDecompte;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Ligne;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Paiement;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Rang;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.PageSize;
import org.openpdf.text.Rectangle;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.section;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.tableau;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.titre;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.SECTION;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Rendus PDF d'un décompte : fiche, cumul HT par groupe, comparatif (FEATURE-imp3-impression-decomptes.md R4). */
@Component
public class DecomptePdfRenderer {

    private static final String CODE = "Code";
    private static final String DESIGNATION = "Désignation";
    private static final String TOTAL_HT = "Total HT";
    private static final String RETRAIT = "   ";

    private final Clock horloge;

    public DecomptePdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    public byte[] fiche(ImpressionDecompte d) {
        return rendre(PageSize.A4, d, doc -> {
            DecompteListItemDto t = d.fiche().decompte();
            section(doc, "Situation des travaux");
            ajouter(doc, tableau(List.of(CODE, DESIGNATION, "Unité", "Qté marché", "Qté antérieure", "Qté période",
                    "Qté cumulée", "PU HT", TOTAL_HT), d.arbre().stream().map(DecomptePdfRenderer::situation).toList()));
            section(doc, "Résultat du métré");
            CumulsDecompte c = d.cumuls();
            ajouter(doc, tableau(List.of("", "HT", "TVA", "TTC"), List.of(montant("Cumul", c.cumul()),
                    montant("Travaux supplémentaires", c.cumulExtras()),
                    montant("Retenues remboursables", c.retenuesRemboursables()),
                    montant("Retenues non remboursables", c.retenuesNonRemboursables()),
                    montant("Total retenues", c.totalRetenues()),
                    montant("Cumul après retenue", c.cumulApresRetenue()),
                    montant("Cumul précédent après retenue", c.cumulPrecedentApresRetenue()))));
            ImpressionDecompte.Retenues r = d.retenues();
            ajouter(doc, tableau(List.of("Assurance décennale", "Assurance TRC", "Compte prorata"),
                    List.of(List.of(texte(r.dec()), texte(r.trc()), texte(r.prorata())))));
            section(doc, "Résultat du décompte");
            ajouter(doc, tableau(List.of("Montant HT", "TVA", "Montant TTC", "Retenue de garantie", "Montant à payer"),
                    List.of(List.of(texte(t.montantHT()), texte(d.fiche().montantTVA()), texte(t.montantTTC()),
                            texte(t.retenueGarantie()), texte(t.netAPayer())))));
            section(doc, "Etat des paiements des décomptes");
            ajouter(doc, tableau(List.of("Date", "Description", "A payer", "Payé", "Solde"), paiements(d.paiements())));
        });
    }

    public byte[] cumulGroupes(ImpressionDecompte d) {
        return rendre(PageSize.A4, d, doc -> {
            DecompteListItemDto t = d.fiche().decompte();
            List<List<String>> lignes = new ArrayList<>();
            lignes.add(List.of(texte(t.lotCode()), texte(t.lotDescription()), texte(d.totalHT())));
            d.arbre().stream().filter(rang -> rang.ligne() == null).forEach(rang -> lignes.add(List.of(
                    RETRAIT.repeat(rang.niveau() + 1) + texte(rang.code()), texte(rang.description()),
                    texte(rang.totalHT()))));
            section(doc, "CUMUL HT PAR GROUPE");
            ajouter(doc, tableau(List.of(CODE, DESIGNATION, TOTAL_HT), lignes));
        });
    }

    public byte[] comparatif(ImpressionDecompte d) {
        return rendre(PageSize.A4.rotate(), d, doc -> {
            List<Rang> groupes = d.arbre().stream().filter(rang -> rang.ligne() == null).toList();
            List<Ligne> lignes = d.arbre().stream().map(Rang::ligne).filter(Objects::nonNull).toList();
            Set<UUID> connus = groupes.stream().map(Rang::groupe).collect(Collectors.toSet());
            for (Rang g : groupes) {
                chapitre(doc, texte(g.description()),
                        lignes.stream().filter(l -> g.groupe().equals(l.groupe())).toList());
            }
            chapitre(doc, "Sans chapitre", lignes.stream()
                    .filter(l -> l.groupe() == null || !connus.contains(l.groupe())).toList());
            ajouter(doc, tableau(List.of("Total général", "Dépense prévue", "Dépense réalisée", "Écart"),
                    List.of(totaux(lignes))));
        });
    }

    private byte[] rendre(Rectangle page, ImpressionDecompte d, Consumer<Document> corps) {
        return MiseEnPagePdf.rendre(page, MiseEnPagePdf.editeLe(horloge), doc -> {
            ImpressionDecompte.EnTete e = d.entete();
            ajouter(doc, paragraphe(texte(e.societe()), SECTION));
            ajouter(doc, paragraphe("Projet : " + texte(e.projet()), NORMAL));
            ajouter(doc, paragraphe("Lot : " + texte(e.description()), NORMAL));
            ajouter(doc, paragraphe("Fournisseur : " + texte(d.fiche().decompte().fournisseurNom()), NORMAL));
            titre(doc, d.titre(texte(d.fiche().decompte().dateDocument())));
            corps.accept(doc);
        });
    }

    private static List<String> situation(Rang rang) {
        String code = RETRAIT.repeat(rang.niveau()) + texte(rang.code());
        Ligne l = rang.ligne();
        if (l == null) {
            return List.of(code, texte(rang.description()), "", "", "", "", "", "", texte(rang.totalHT()));
        }
        return List.of(code, texte(l.description()), texte(l.unite()), texte(l.quantiteMarche()),
                texte(l.quantiteAnterieure()), texte(l.quantite()), texte(l.quantiteCumulee()), texte(l.prixHT()),
                texte(l.totalHT()));
    }

    private static List<String> montant(String libelle, Montant m) {
        return m == null ? List.of(libelle, "", "", "") : List.of(libelle, texte(m.ht()), texte(m.tva()), texte(m.ttc()));
    }

    /** Solde courant : Σ à payer − Σ payé, dans l'ordre des décomptes. */
    private static List<List<String>> paiements(List<Paiement> paiements) {
        List<List<String>> lignes = new ArrayList<>();
        BigDecimal solde = BigDecimal.ZERO;
        for (Paiement p : paiements) {
            solde = solde.add(z(p.aPayer())).subtract(z(p.paye()));
            lignes.add(List.of(texte(p.date()), texte(p.description()), texte(p.aPayer()), texte(p.paye()),
                    texte(solde)));
        }
        return lignes;
    }

    private static void chapitre(Document doc, String libelle, List<Ligne> lignes) {
        if (lignes.isEmpty()) {
            return;
        }
        section(doc, libelle);
        List<List<String>> rangees = new ArrayList<>(lignes.stream().map(DecomptePdfRenderer::comparaison).toList());
        List<String> t = totaux(lignes);
        rangees.add(List.of("", "Sous total chapitre " + libelle, "", "", "", t.get(1), "", t.get(2), t.get(3)));
        ajouter(doc, tableau(List.of(CODE, DESIGNATION, "Unité", "Qté prévue", "PU prévu", "Dépense prévue",
                "Qté réalisée", "Dépense réalisée", "Écart"), rangees));
    }

    private static List<String> comparaison(Ligne l) {
        BigDecimal prevue = prevue(l);
        return List.of(texte(l.code()), texte(l.description()), texte(l.unite()), texte(l.quantitePrevue()),
                texte(l.prixPrevu()), texte(prevue), texte(l.quantiteCumulee()), texte(l.totalHT()),
                texte(prevue.subtract(z(l.totalHT()))));
    }

    private static List<String> totaux(List<Ligne> lignes) {
        BigDecimal prevue = lignes.stream().map(DecomptePdfRenderer::prevue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal realisee = lignes.stream().map(l -> z(l.totalHT())).reduce(BigDecimal.ZERO, BigDecimal::add);
        return List.of("", texte(prevue), texte(realisee), texte(prevue.subtract(realisee)));
    }

    private static BigDecimal prevue(Ligne l) {
        return z(l.quantitePrevue()).multiply(z(l.prixPrevu()));
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
