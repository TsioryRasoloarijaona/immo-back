package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.TypeExport;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto.LigneDocumentAchatDto;
import com.tsix.immocrm.dto.achat.DocumentAchatListItemDto;
import com.tsix.immocrm.dto.achat.RecapTvaAchatDto;
import com.tsix.immocrm.dto.achat.RetenuesAvancesAchatDto;
import com.tsix.immocrm.dto.achat.RetenuesAvancesAchatDto.RetenueAchatDto;
import com.tsix.immocrm.services.achat.RequetesDocumentsAchat.LigneReglementImprime;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import static com.tsix.immocrm.web.export.MiseEnPagePdf.GRAS;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.SECTION;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.TITRE;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.entete;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.nouvelleCellule;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/**
 * États OMRAN d'une pièce d'achat, bande par bande : « Paiement Approuvé » (VIREMENT, FEATURE-lc8b R4-R9) et FICHE
 * de la facture, de l'avoir et de la pièce à payer (FEATURE-imp1-impression-factures.md R4).
 */
@Component
public class PaiementApprouvePdfRenderer {

    /** Modèle OMRAN rendu ; seul VIREMENT n'a pas « Edité le … » en pied de page. */
    public enum Modele {
        VIREMENT(true), FICHE_FACTURE(true), FICHE_AVOIR(false), FICHE_A_PAYER(false);

        /** Titre « Paiement Approuvé » et zone « Signature ». */
        private final boolean paiementApprouve;

        Modele(boolean paiementApprouve) {
            this.paiementApprouve = paiementApprouve;
        }
    }

    private static final String VIDE = "—";
    private static final DateTimeFormatter EDITE_LE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final RetenuesAvancesAchatDto SANS_RETENUE =
            new RetenuesAvancesAchatDto(null, null, null, null, null, null, null, null, null, null, null);

    private record ColonneLigne(String titre, Function<LigneDocumentAchatDto, String> valeur, boolean aDroite) {
    }

    private static final ColonneLigne CODE = new ColonneLigne("Code", l -> vide(l.code()), false);
    private static final ColonneLigne DESCRIPTION = new ColonneLigne("Description", l -> vide(l.designation()), false);
    private static final ColonneLigne UNITE = new ColonneLigne("Unité", l -> vide(l.unite()), false);
    private static final ColonneLigne QUANTITE = new ColonneLigne("Quantité", l -> nombre(l.quantite()), true);
    private static final ColonneLigne PU_HT = new ColonneLigne("PU HT", l -> montant(l.prixUnitaireHT()), true);
    private static final ColonneLigne TVA = new ColonneLigne("TVA (%)", l -> taux(l.tauxTVA()), true);
    private static final ColonneLigne REMISE = new ColonneLigne("Rem. (%)", l -> taux(l.remisePourcent()), true);
    private static final ColonneLigne PU_TTC = new ColonneLigne("PU TTC", l -> montant(l.prixUnitaireTTC()), true);
    private static final ColonneLigne TOTAL_HT = new ColonneLigne("Total HT", l -> montant(l.totalHT()), true);
    private static final ColonneLigne TOTAL_TTC = new ColonneLigne("Total TTC", l -> montant(l.totalTTC()), true);

    /** Ligne du pied : libellé, taux en % (null sans taux), montant. */
    private record LignePied(String libelle, BigDecimal taux, BigDecimal montant) {

        static LignePied de(String libelle, BigDecimal montant) {
            return new LignePied(libelle, null, montant);
        }

        static LignePied de(String libelle, RetenueAchatDto retenue) {
            if (retenue == null) {
                return de(libelle, (BigDecimal) null);
            }
            BigDecimal ratio = retenue.ratio();
            return new LignePied(libelle, ratio == null ? null : ratio.movePointRight(2), retenue.montant());
        }
    }

    private final Clock horloge;

    public PaiementApprouvePdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    public byte[] rendre(DocumentAchatDetailDto fiche, List<LigneReglementImprime> reglements) {
        return rendre(Modele.VIREMENT, fiche, reglements);
    }

    public byte[] rendre(Modele modele, DocumentAchatDetailDto fiche, List<LigneReglementImprime> reglements) {
        DocumentAchatListItemDto d = fiche.document();
        Consumer<Document> contenu = doc -> {
            if (modele.paiementApprouve) {
                Paragraph titre = paragraphe("Paiement Approuvé", TITRE);
                titre.setAlignment(Element.ALIGN_CENTER);
                ajouter(doc, titre);
            }
            ajouter(doc, paragraphe(vide(d.description()), SECTION));
            ajouter(doc, enTete(modele, fiche));
            corps(doc, modele, fiche);
            bloc(doc, "Règlements", reglements(reglements));
            ajouter(doc, paragraphe("Reste à régler : " + montant(d.resteARegler()), GRAS));
            if (modele.paiementApprouve) {
                Paragraph signature = paragraphe("Signature", SECTION);
                signature.setAlignment(Element.ALIGN_RIGHT);
                signature.setSpacingBefore(24);
                ajouter(doc, signature);
            }
        };
        if (modele == Modele.VIREMENT) {
            return MiseEnPagePdf.rendre(PageSize.A4, contenu);
        }
        return MiseEnPagePdf.rendre(PageSize.A4, "Edité le " + LocalDateTime.now(horloge).format(EDITE_LE), contenu);
    }

    /** Ordre des bandes : celui du modèle VIREMENT, ou celui des fiches OMRAN (notes d'abord, TVA avant totaux). */
    private static void corps(Document doc, Modele modele, DocumentAchatDetailDto fiche) {
        PdfPTable lignes = lignes(colonnes(modele), fiche.lignes());
        Paragraph notes = paragraphe(vide(fiche.notes()), NORMAL);
        PdfPTable totaux = pied(pied(modele, fiche));
        PdfPTable tva = recapTva(fiche.recapTva());
        if (modele == Modele.VIREMENT) {
            bloc(doc, "Lignes", lignes);
            bloc(doc, "Notes", notes);
            bloc(doc, "Totaux", totaux);
            bloc(doc, "Récapitulatif TVA", tva);
        } else {
            bloc(doc, "Notes", notes);
            if (modele == Modele.FICHE_AVOIR) {
                bloc(doc, "Notes 2", paragraphe(vide(fiche.note2()), NORMAL));
            }
            bloc(doc, "Lignes", lignes);
            bloc(doc, "Récapitulatif TVA", tva);
            bloc(doc, "Totaux", totaux);
        }
    }

    private static List<ColonneLigne> colonnes(Modele modele) {
        return switch (modele) {
            case VIREMENT -> List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, TVA, TOTAL_HT, REMISE, TOTAL_TTC);
            case FICHE_FACTURE -> List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, REMISE, TOTAL_HT, TOTAL_TTC);
            case FICHE_AVOIR -> List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, REMISE, TVA, TOTAL_HT, TOTAL_TTC);
            case FICHE_A_PAYER ->
                    List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, REMISE, TVA, PU_TTC, TOTAL_HT, TOTAL_TTC);
        };
    }

    private static void bloc(Document doc, String titre, Element element) {
        Paragraph p = paragraphe(titre, SECTION);
        p.setSpacingBefore(8);
        p.setSpacingAfter(4);
        ajouter(doc, p);
        ajouter(doc, element);
    }

    private static PdfPTable enTete(Modele modele, DocumentAchatDetailDto fiche) {
        DocumentAchatListItemDto d = fiche.document();
        PdfPTable table = tableau(4);
        String[][] champs = {{"Code", d.code()}, {"Date", date(d.dateDocument())}, {"Échéance", date(d.dateEcheance())},
                {"Module", d.moduleLibelle()}, {"Entité juridique", d.societeNom()}, {"Fournisseur", d.fournisseurNom()},
                {"Réf. interne", d.reference()}, {"Personne à contacter", d.personneAContacter()},
                {"Projet", d.projetCode()}, {"Dossier de groupement", d.dossierGroupement()}, {"Lot", d.lotCode()},
                champNature(modele, fiche)};
        for (String[] champ : champs) {
            table.addCell(nouvelleCellule(champ[0], false, true));
            table.addCell(nouvelleCellule(champ[0].isEmpty() ? "" : vide(champ[1]), false, false));
        }
        return table;
    }

    /** Champ propre au modèle (libellé seul dans le modèle OMRAN pour « DATE A.R FISCALE »). */
    private static String[] champNature(Modele modele, DocumentAchatDetailDto fiche) {
        return switch (modele) {
            case VIREMENT -> new String[]{"", ""};
            case FICHE_FACTURE -> new String[]{"DATE A.R FISCALE", null};
            case FICHE_AVOIR -> new String[]{"Facture source", fiche.factureSourceCode()};
            case FICHE_A_PAYER -> new String[]{"Etat", fiche.document().statutDescription()};
        };
    }

    private static PdfPTable lignes(List<ColonneLigne> colonnes, List<LigneDocumentAchatDto> lignes) {
        PdfPTable table = tableau(colonnes.size());
        table.setHeaderRows(1);
        for (ColonneLigne colonne : colonnes) {
            table.addCell(entete(colonne.titre()));
        }
        if (lignes.isEmpty()) {
            PdfPCell aucune = nouvelleCellule("Aucune ligne", false, false);
            aucune.setColspan(colonnes.size());
            table.addCell(aucune);
        }
        for (LigneDocumentAchatDto l : lignes) {
            for (ColonneLigne colonne : colonnes) {
                table.addCell(nouvelleCellule(colonne.valeur().apply(l), colonne.aDroite(), false));
            }
        }
        return table;
    }

    /** Totaux, retenues selon le modèle (voir FEATURE-imp1-impression-factures.md, décision 3), net à payer. */
    private static List<LignePied> pied(Modele modele, DocumentAchatDetailDto fiche) {
        DocumentAchatListItemDto d = fiche.document();
        List<LignePied> totaux = List.of(LignePied.de("Total HT", d.montantHT()),
                LignePied.de("Total TVA", d.montantTVA()), LignePied.de("Total TTC", d.montantTTC()),
                LignePied.de("Montant Régul.", fiche.regularisation()), LignePied.de("Timbre fiscal", fiche.timbreFiscal()));
        return Stream.of(totaux, retenues(modele, fiche), List.of(LignePied.de("Net à payer", d.montantAPayer())))
                .flatMap(List::stream).toList();
    }

    private static List<LignePied> retenues(Modele modele, DocumentAchatDetailDto fiche) {
        RetenuesAvancesAchatDto r = fiche.retenuesAvances() == null ? SANS_RETENUE : fiche.retenuesAvances();
        boolean complet = modele == Modele.FICHE_AVOIR
                || (modele != Modele.FICHE_A_PAYER && fiche.document().lotId() != null);
        if (complet) {
            return List.of(LignePied.de("Amortissement d'avance sur marché", r.amortissementAvance()),
                    LignePied.de("Retenue d'assurance décennale", r.assuranceDecennale()),
                    LignePied.de("Retenue d'assurance tous risques chantier", r.assuranceTRC()),
                    LignePied.de("Retenue de garantie", r.retenueGarantie()),
                    LignePied.de("Retenue de compte prorata", r.compteProrata()),
                    LignePied.de("Amortissement d'avance sur décompte", r.avanceSurDecompte()),
                    LignePied.de("Remboursement approvisionnement", r.approvisionnement()),
                    LignePied.de("Retenues forfaitaires", r.retenuesForfaitaires()),
                    LignePied.de("Remboursement compte prorata", r.remboursementProrata()),
                    LignePied.de("Fluctuation", r.remboursementFluctuations()));
        }
        return modele == Modele.FICHE_A_PAYER ? List.of()
                : List.of(LignePied.de("Amortissement d'avance", r.amortissementAvance()));
    }

    private static PdfPTable pied(List<LignePied> lignes) {
        PdfPTable table = tableau(3);
        table.setWidthPercentage(60);
        table.setHorizontalAlignment(Element.ALIGN_RIGHT);
        for (LignePied l : lignes) {
            table.addCell(nouvelleCellule(l.libelle(), false, true));
            table.addCell(nouvelleCellule(l.taux() == null ? "" : taux(l.taux()), true, false));
            table.addCell(nouvelleCellule(montant(l.montant()), true, false));
        }
        return table;
    }

    private static PdfPTable recapTva(List<RecapTvaAchatDto> recap) {
        PdfPTable table = tableau(3);
        table.setWidthPercentage(50);
        table.setHorizontalAlignment(Element.ALIGN_LEFT);
        for (String colonne : new String[]{"Base", "TVA (%)", "Montant"}) {
            table.addCell(entete(colonne));
        }
        for (RecapTvaAchatDto r : recap) {
            table.addCell(nouvelleCellule(montant(r.base()), true, false));
            table.addCell(nouvelleCellule(taux(r.tauxTVA()), true, false));
            table.addCell(nouvelleCellule(montant(r.montantTVA()), true, false));
        }
        return table;
    }

    private static PdfPTable reglements(List<LigneReglementImprime> reglements) {
        PdfPTable table = tableau(4);
        for (String colonne : new String[]{"Date", "Description", "Montant", "Affectation"}) {
            table.addCell(entete(colonne));
        }
        for (LigneReglementImprime r : reglements) {
            table.addCell(nouvelleCellule(date(r.date()), false, false));
            table.addCell(nouvelleCellule(vide(r.description()), false, false));
            table.addCell(nouvelleCellule(montant(r.montant()), true, false));
            table.addCell(nouvelleCellule(montant(r.affectation()), true, false));
        }
        return table;
    }

    private static PdfPTable tableau(int colonnes) {
        PdfPTable table = new PdfPTable(colonnes);
        table.setWidthPercentage(100);
        table.setSpacingBefore(4);
        return table;
    }

    private static String vide(String valeur) {
        return valeur == null || valeur.isBlank() ? VIDE : valeur;
    }

    private static String date(LocalDate valeur) {
        return valeur == null ? VIDE : texte(valeur);
    }

    private static String montant(BigDecimal valeur) {
        return texte(valeur == null ? BigDecimal.ZERO : valeur) + " DH";
    }

    private static String nombre(BigDecimal valeur) {
        return valeur == null ? VIDE : texte(valeur, TypeExport.NOMBRE);
    }

    private static String taux(BigDecimal valeur) {
        return valeur == null ? VIDE : nombre(valeur) + " %";
    }
}
