package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.TypeExport;
import com.tsix.immocrm.domain.achat.SoldeDocumentAchat;
import com.tsix.immocrm.services.achat.document.CumulLivraison.LigneCumulee;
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
import java.util.ArrayList;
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

    /** Modèle OMRAN rendu ; seuls VIREMENT et FICHE_COMMANDE n'ont pas « Edité le … » en pied (les deux BL l'ont). */
    public enum Modele {
        VIREMENT(true, false, false), FICHE_FACTURE(true, false, false), FICHE_AVOIR(false, false, false),
        FICHE_A_PAYER(false, false, false), FICHE_COMMANDE(false, true, true), FICHE_COMMANDE_GROUPEE(false, true, true),
        FICHE_LIVRAISON(false, true, false), FICHE_LIVRAISON_GROUPEE(false, true, false),
        FICHE_DEVIS(false, true, false), FICHE_DEVIS_GROUPEE(false, true, false);

        /** Titre « Paiement Approuvé » et zone « Signature ». */
        private final boolean paiementApprouve;
        /** Bons de commande et de livraison (FEATURE-imp4a, imp4b) : ni retenue, ni règlements. */
        private final boolean sansReglement;
        /** Bon de commande : « Livraison » en en-tête. */
        private final boolean dateLivraison;

        Modele(boolean paiementApprouve, boolean sansReglement, boolean dateLivraison) {
            this.paiementApprouve = paiementApprouve;
            this.sansReglement = sansReglement;
            this.dateLivraison = dateLivraison;
        }
    }

    private static final String VIDE = "—";
    private static final String NET_A_PAYER = "Net à payer";
    private static final RetenuesAvancesAchatDto SANS_RETENUE =
            new RetenuesAvancesAchatDto(null, null, null, null, null, null, null, null, null, null, null);

    private record ColonneLigne<T>(String titre, Function<T, String> valeur, boolean aDroite) {
    }

    private static final ColonneLigne<LigneDocumentAchatDto> CODE = new ColonneLigne<>("Code", l -> vide(l.code()), false);
    private static final ColonneLigne<LigneDocumentAchatDto> DESCRIPTION =
            new ColonneLigne<>("Description", l -> vide(l.designation()), false);
    private static final ColonneLigne<LigneDocumentAchatDto> UNITE = new ColonneLigne<>("Unité", l -> vide(l.unite()), false);
    private static final ColonneLigne<LigneDocumentAchatDto> QUANTITE =
            new ColonneLigne<>("Quantité", l -> nombre(l.quantite()), true);
    private static final ColonneLigne<LigneDocumentAchatDto> PU_HT =
            new ColonneLigne<>("PU HT", l -> montant(l.prixUnitaireHT()), true);
    private static final ColonneLigne<LigneDocumentAchatDto> TVA = new ColonneLigne<>("TVA (%)", l -> taux(l.tauxTVA()), true);
    private static final ColonneLigne<LigneDocumentAchatDto> REMISE =
            new ColonneLigne<>("Rem. (%)", l -> taux(l.remisePourcent()), true);
    private static final ColonneLigne<LigneDocumentAchatDto> PU_TTC =
            new ColonneLigne<>("PU TTC", l -> montant(l.prixUnitaireTTC()), true);
    private static final ColonneLigne<LigneDocumentAchatDto> TOTAL_HT =
            new ColonneLigne<>("Total HT", l -> montant(l.totalHT()), true);
    // Décision 1 de FEATURE-imp4a : une ligne = un forfait, les deux colonnes portent le Total HT de la ligne.
    private static final ColonneLigne<LigneDocumentAchatDto> FORFAIT_HT =
            new ColonneLigne<>("Forfait HT", TOTAL_HT.valeur(), true);
    private static final ColonneLigne<LigneDocumentAchatDto> TOTAL_TTC =
            new ColonneLigne<>("Total TTC", l -> montant(l.totalTTC()), true);

    // FICHE du BL (FEATURE-imp4b « État 1 ») : montants sans « DH », comme le modèle OMRAN.
    private static final List<ColonneLigne<LigneCumulee>> COLONNES_CUMUL = List.of(cumulee(CODE), cumulee(DESCRIPTION),
            cumulee(UNITE), new ColonneLigne<>("Qté. comman.", l -> nombre(l.commande()), true),
            new ColonneLigne<>("Qté. antér.", l -> nombre(l.anterieur()), true),
            new ColonneLigne<>("Qté. B.L.", l -> nombre(l.ligne().quantite()), true),
            new ColonneLigne<>("Qté. cumulée", l -> nombre(l.cumulee()), true),
            new ColonneLigne<>(PU_HT.titre(), l -> chiffre(l.ligne().prixUnitaireHT()), true), cumulee(REMISE),
            cumulee(TVA), new ColonneLigne<>(TOTAL_HT.titre(), l -> chiffre(l.totalHT()), true),
            new ColonneLigne<>(TOTAL_TTC.titre(), l -> chiffre(l.totalTTC()), true));
    private static final List<ColonneLigne<RecapTvaAchatDto>> RECAP_TVA = colonnesTva(PaiementApprouvePdfRenderer::montant);
    private static final List<ColonneLigne<RecapTvaAchatDto>> TVA_CUMULEE = colonnesTva(PaiementApprouvePdfRenderer::chiffre);

    /** Bandes propres au rendu : champs de nature en en-tête, lignes, récap TVA, totaux. */
    private record Bandes(List<String[]> champs, PdfPTable lignes, PdfPTable tva, PdfPTable totaux) {
    }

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
        return rendre(modele, fiche, reglements, new Bandes(champsNature(modele, fiche),
                lignes(colonnes(modele), fiche.lignes()), recapTva(fiche.recapTva()), pied(pied(modele, fiche))));
    }

    /** FICHE d'un bon de livraison : lignes, récap TVA et totaux cumulés (FEATURE-imp4b « État 1 »). */
    public byte[] rendre(DocumentAchatDetailDto fiche, CumulLivraison cumul) {
        SoldeDocumentAchat s = cumul.solde();
        List<LignePied> totaux = Stream.concat(totaux(cumul.montantHT(), cumul.montantTVA(), cumul.montantTTC()).stream(),
                Stream.of(LignePied.de(NET_A_PAYER, s.montantAPayer()), LignePied.de("Total reglé", s.montantRegle()),
                        LignePied.de("Total reste", s.resteARegler()))).toList();
        return rendre(Modele.FICHE_LIVRAISON, fiche, List.of(), new Bandes(
                List.<String[]>of(new String[]{"Bon de commande", cumul.bonCommande()}),
                lignes(COLONNES_CUMUL, cumul.lignes()), lignes(TVA_CUMULEE, cumul.recapTva()), pied(totaux)));
    }

    private byte[] rendre(Modele modele, DocumentAchatDetailDto fiche, List<LigneReglementImprime> reglements,
                          Bandes bandes) {
        DocumentAchatListItemDto d = fiche.document();
        Consumer<Document> contenu = doc -> {
            if (modele.paiementApprouve) {
                Paragraph titre = paragraphe("Paiement Approuvé", TITRE);
                titre.setAlignment(Element.ALIGN_CENTER);
                ajouter(doc, titre);
            }
            ajouter(doc, paragraphe(vide(d.description()), SECTION));
            ajouter(doc, enTete(modele, fiche, bandes.champs()));
            corps(doc, modele, fiche, bandes);
            if (!modele.sansReglement) {
                bloc(doc, "Règlements", reglements(reglements));
                ajouter(doc, paragraphe("Reste à régler : " + montant(d.resteARegler()), GRAS));
            }
            if (modele.paiementApprouve) {
                Paragraph signature = paragraphe("Signature", SECTION);
                signature.setAlignment(Element.ALIGN_RIGHT);
                signature.setSpacingBefore(24);
                ajouter(doc, signature);
            }
        };
        if (modele == Modele.VIREMENT || modele == Modele.FICHE_COMMANDE) {
            return MiseEnPagePdf.rendre(PageSize.A4, contenu);
        }
        return MiseEnPagePdf.rendre(PageSize.A4, MiseEnPagePdf.editeLe(horloge), contenu);
    }

    /** Ordre des bandes : celui du modèle VIREMENT, ou celui des fiches OMRAN (notes d'abord, TVA avant totaux). */
    private static void corps(Document doc, Modele modele, DocumentAchatDetailDto fiche, Bandes bandes) {
        PdfPTable lignes = bandes.lignes();
        Paragraph notes = paragraphe(vide(fiche.notes()), NORMAL);
        PdfPTable totaux = bandes.totaux();
        PdfPTable tva = bandes.tva();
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
            if (colonnes(modele).contains(FORFAIT_HT)) {
                bloc(doc, "Notes 2", paragraphe(vide(fiche.note2()), NORMAL));
            }
        }
    }

    /** Colonnes de la pièce seule ; FICHE_LIVRAISON n'y passe que sans cumul. */
    private static List<ColonneLigne<LigneDocumentAchatDto>> colonnes(Modele modele) {
        return switch (modele) {
            case VIREMENT -> List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, TVA, TOTAL_HT, REMISE, TOTAL_TTC);
            case FICHE_FACTURE -> List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, REMISE, TOTAL_HT, TOTAL_TTC);
            case FICHE_AVOIR, FICHE_COMMANDE, FICHE_LIVRAISON, FICHE_DEVIS ->
                    List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, REMISE, TVA, TOTAL_HT, TOTAL_TTC);
            case FICHE_COMMANDE_GROUPEE, FICHE_LIVRAISON_GROUPEE, FICHE_DEVIS_GROUPEE ->
                    List.of(CODE, DESCRIPTION, FORFAIT_HT, TOTAL_HT);
            case FICHE_A_PAYER ->
                    List.of(CODE, DESCRIPTION, UNITE, QUANTITE, PU_HT, REMISE, TVA, PU_TTC, TOTAL_HT, TOTAL_TTC);
        };
    }

    static void bloc(Document doc, String titre, Element element) {
        Paragraph p = paragraphe(titre, SECTION);
        p.setSpacingBefore(8);
        p.setSpacingAfter(4);
        ajouter(doc, p);
        ajouter(doc, element);
    }

    private static PdfPTable enTete(Modele modele, DocumentAchatDetailDto fiche, List<String[]> nature) {
        DocumentAchatListItemDto d = fiche.document();
        PdfPTable table = tableau(4);
        List<String[]> champs = new ArrayList<>(List.of(new String[][]{{"Code", d.code()},
                {"Date", date(d.dateDocument())}, {"Échéance", date(d.dateEcheance())},
                {"Module", d.moduleLibelle()}, {"Entité juridique", d.societeNom()}, {"Fournisseur", d.fournisseurNom()},
                {"Réf. interne", d.reference()}, {"Personne à contacter", d.personneAContacter()},
                {"Projet", d.projetCode()}, {"Dossier de groupement", d.dossierGroupement()}, {"Lot", d.lotCode()}}));
        if (modele.dateLivraison) {
            champs.add(3, new String[]{"Livraison", date(fiche.dateLivraisonSouhaitee())});
        }
        champs.addAll(nature);
        for (String[] champ : champs) {
            table.addCell(nouvelleCellule(champ[0], false, true));
            table.addCell(nouvelleCellule(champ[0].isEmpty() ? "" : vide(champ[1]), false, false));
        }
        // Une rangée incomplète n'est pas imprimée par OpenPDF.
        table.completeRow();
        return table;
    }

    /** Champs propres au modèle (libellé seul dans le modèle OMRAN pour « DATE A.R FISCALE »). */
    private static List<String[]> champsNature(Modele modele, DocumentAchatDetailDto fiche) {
        return switch (modele) {
            case VIREMENT -> List.<String[]>of(new String[]{"", ""});
            case FICHE_FACTURE -> List.<String[]>of(new String[]{"DATE A.R FISCALE", null});
            case FICHE_AVOIR -> List.<String[]>of(new String[]{"Facture source", fiche.factureSourceCode()});
            case FICHE_A_PAYER, FICHE_COMMANDE ->
                    List.<String[]>of(new String[]{"Etat", fiche.document().statutDescription()});
            case FICHE_COMMANDE_GROUPEE, FICHE_LIVRAISON, FICHE_LIVRAISON_GROUPEE -> List.of();
            // Texte fixe du modèle OMRAN, masqué quand IsSelected = 0 (FEATURE-imp5a décision 5).
            case FICHE_DEVIS, FICHE_DEVIS_GROUPEE -> fiche.devisSelectionne()
                    ? List.<String[]>of(new String[]{"Sélection", "Ce devis a été sélectionné"}) : List.of();
        };
    }

    private static ColonneLigne<LigneCumulee> cumulee(ColonneLigne<LigneDocumentAchatDto> colonne) {
        return new ColonneLigne<>(colonne.titre(), l -> colonne.valeur().apply(l.ligne()), colonne.aDroite());
    }

    private static <T> PdfPTable lignes(List<ColonneLigne<T>> colonnes, List<T> lignes) {
        PdfPTable table = tableau(colonnes.size());
        table.setHeaderRows(1);
        for (ColonneLigne<T> colonne : colonnes) {
            table.addCell(entete(colonne.titre()));
        }
        if (lignes.isEmpty()) {
            PdfPCell aucune = nouvelleCellule("Aucune ligne", false, false);
            aucune.setColspan(colonnes.size());
            table.addCell(aucune);
        }
        for (T l : lignes) {
            for (ColonneLigne<T> colonne : colonnes) {
                table.addCell(nouvelleCellule(colonne.valeur().apply(l), colonne.aDroite(), false));
            }
        }
        return table;
    }

    /** Totaux, retenues selon le modèle (voir FEATURE-imp1-impression-factures.md, décision 3), net à payer. */
    private static List<LignePied> pied(Modele modele, DocumentAchatDetailDto fiche) {
        DocumentAchatListItemDto d = fiche.document();
        List<LignePied> regul = List.of(LignePied.de("Montant Régul.", fiche.regularisation()),
                LignePied.de("Timbre fiscal", fiche.timbreFiscal()));
        return Stream.of(totaux(d.montantHT(), d.montantTVA(), d.montantTTC()), regul, retenues(modele, fiche),
                List.of(LignePied.de(NET_A_PAYER, d.montantAPayer()))).flatMap(List::stream).toList();
    }

    private static List<LignePied> totaux(BigDecimal ht, BigDecimal tva, BigDecimal ttc) {
        return List.of(LignePied.de("Total HT", ht), LignePied.de("Total TVA", tva), LignePied.de("Total TTC", ttc));
    }

    private static List<LignePied> retenues(Modele modele, DocumentAchatDetailDto fiche) {
        RetenuesAvancesAchatDto r = fiche.retenuesAvances() == null ? SANS_RETENUE : fiche.retenuesAvances();
        if (modele == Modele.FICHE_A_PAYER || modele.sansReglement) {
            return List.of();
        }
        boolean complet = modele == Modele.FICHE_AVOIR || fiche.document().lotId() != null;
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
        return List.of(LignePied.de("Amortissement d'avance", r.amortissementAvance()));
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
        for (ColonneLigne<RecapTvaAchatDto> colonne : RECAP_TVA) {
            table.addCell(entete(colonne.titre()));
        }
        for (RecapTvaAchatDto r : recap) {
            for (ColonneLigne<RecapTvaAchatDto> colonne : RECAP_TVA) {
                table.addCell(nouvelleCellule(colonne.valeur().apply(r), true, false));
            }
        }
        return table;
    }

    /** Récap TVA OMRAN (BuyDocumentVatLine) : Base | TVA (%) | Montant. */
    private static List<ColonneLigne<RecapTvaAchatDto>> colonnesTva(Function<BigDecimal, String> format) {
        return List.of(new ColonneLigne<>("Base", r -> format.apply(r.base()), true),
                new ColonneLigne<>(TVA.titre(), r -> taux(r.tauxTVA()), true),
                new ColonneLigne<>("Montant", r -> format.apply(r.montantTVA()), true));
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
        return chiffre(valeur) + " DH";
    }

    private static String chiffre(BigDecimal valeur) {
        return texte(valeur == null ? BigDecimal.ZERO : valeur);
    }

    private static String nombre(BigDecimal valeur) {
        return valeur == null ? VIDE : texte(valeur, TypeExport.NOMBRE);
    }

    private static String taux(BigDecimal valeur) {
        return valeur == null ? VIDE : nombre(valeur) + " %";
    }
}
