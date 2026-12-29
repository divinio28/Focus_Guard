//! Checks a source list against legitimate sites an adult filter must not block.
//!
//! The corpus favors the sites such filters are known to get wrong. The list
//! shipped with the app is checked on every run. Another source list can be
//! checked by hand:
//!
//! `FOCUS_GUARD_LIST=path/to/list.txt cargo test -p focus-protection
//! --test false_positives -- --ignored --nocapture`

use std::collections::BTreeSet;

use focus_protection::{Domain, DomainList};

/// Category, language of the audience, domains.
const SITES: &[(&str, &str, &str)] = &[
    (
        "health",
        "en",
        "who.int nhs.uk cdc.gov nih.gov medlineplus.gov mayoclinic.org clevelandclinic.org
         hopkinsmedicine.org webmd.com healthline.com medicalnewstoday.com patient.info
         cancer.org cancerresearchuk.org breastcancer.org heart.org diabetes.org mind.org.uk
         nami.org samhsa.gov nimh.nih.gov mhanational.org prostatecanceruk.org
         macmillan.org.uk msdmanuals.com drugs.com endometriosis-uk.org menopause.org",
    ),
    (
        "health",
        "fr",
        "ameli.fr sante.fr santepubliquefrance.fr inserm.fr has-sante.fr ansm.sante.fr
         doctissimo.fr vidal.fr passeportsante.net e-sante.fr santemagazine.fr topsante.com
         chu-toulouse.fr aphp.fr chu-lyon.fr ligue-cancer.net e-cancer.fr fondation-arc.org
         federationdesdiabetiques.org fedecardio.org psycom.org unafam.org
         tabac-info-service.fr mangerbouger.fr pasteur.fr inrs.fr mutualite.fr croix-rouge.fr",
    ),
    (
        "sex education",
        "en",
        "plannedparenthood.org scarleteen.com amaze.org brook.org.uk
         bishuk.com guttmacher.org advocatesforyouth.org
         ashasexualhealth.org sexwise.org.uk fpa.org.uk tht.org.uk avert.org
         stonewall.org.uk thetrevorproject.org glaad.org bedsider.org
         kidshealth.org teenshealth.org ippf.org
         sfaf.org aidsmap.com unaids.org",
    ),
    (
        "sex education",
        "fr",
        "onsexprime.fr ivg.gouv.fr questionsexualite.fr sexualites-info-sante.fr
         planning-familial.org choisirsacontraception.fr sida-info-service.org sidaction.org
         aides.org filsantejeunes.com info-ist.fr gynandco.fr sos-homophobie.org
         le-refuge.org centre-hubertine-auclert.fr ligneazur.org cfes.fr
         avortementancic.net contraceptions.org lecrips-idf.net solidarite-sida.org
         sexandu.ca",
    ),
    (
        "victim support",
        "en",
        "rainn.org thehotline.org womensaid.org.uk refuge.org.uk rapecrisis.org.uk
         victimsupport.org.uk nspcc.org.uk childline.org.uk loveisrespect.org
         nsvrc.org 1in6.org malesurvivor.org missingkids.org stopitnow.org
         iwf.org.uk thorn.org cybercivilrights.org galop.org.uk survivorsuk.org
         samaritans.org crisistextline.org 988lifeline.org childhelp.org
         pandorasproject.org joyfulheartfoundation.org fightthenewdrug.org
         yourbrainonporn.com nofap.com",
    ),
    (
        "victim support",
        "fr",
        "arretonslesviolences.gouv.fr solidaritefemmes.org france-victimes.fr
         allo119.gouv.fr stop-violences-femmes.gouv.fr
         violencesfemmesinfo.fr memoiretraumatique.org cfcv.asso.fr
         colosseauxpiedsdargile.org lenfantbleu.org innocenceendanger.org
         e-enfance.org pointdecontact.net cybermalveillance.gouv.fr
         internet-signalement.gouv.fr sosamitie.org suicide-ecoute.fr
         fnsf.org jeunesviolencesecoute.fr addictaide.fr drogues-info-service.fr
         alcool-info-service.fr joueurs-info-service.fr ecpat-france.fr
         lavoixdelenfant.org 3018.fr nousaussi.org",
    ),
    (
        "news",
        "en",
        "bbc.com bbc.co.uk theguardian.com nytimes.com washingtonpost.com reuters.com
         apnews.com cnn.com npr.org aljazeera.com independent.co.uk telegraph.co.uk
         ft.com economist.com bloomberg.com time.com usatoday.com latimes.com
         theatlantic.com vox.com politico.com euronews.com dw.com cbc.ca abc.net.au
         nbcnews.com cbsnews.com news.sky.com mirror.co.uk dailymail.co.uk thesun.co.uk
         buzzfeed.com huffpost.com vice.com cosmopolitan.com",
    ),
    (
        "news",
        "fr",
        "lemonde.fr lefigaro.fr liberation.fr leparisien.fr lexpress.fr lepoint.fr
         nouvelobs.com francetvinfo.fr radiofrance.fr rfi.fr france24.com bfmtv.com
         tf1info.fr 20minutes.fr ouest-france.fr sudouest.fr ladepeche.fr lavoixdunord.fr
         lesechos.fr la-croix.com humanite.fr mediapart.fr courrierinternational.com
         lexpress.mg midi-madagasikara.mg rtbf.be lesoir.be letemps.ch rts.ch
         lapresse.ca ledevoir.com radio-canada.ca jeuneafrique.com slate.fr
         madmoizelle.com marieclaire.fr",
    ),
    (
        "schools",
        "en",
        "harvard.edu mit.edu stanford.edu ox.ac.uk cam.ac.uk imperial.ac.uk ucl.ac.uk
         essex.ac.uk sussex.ac.uk middlesex.edu mdx.ac.uk berkeley.edu yale.edu
         princeton.edu columbia.edu cornell.edu ed.ac.uk manchester.ac.uk
         open.ac.uk utoronto.ca mcgill.ca unimelb.edu.au khanacademy.org coursera.org
         edx.org bbcbitesize.co.uk duolingo.com quizlet.com sparknotes.com
         britannica.com wikipedia.org scholar.google.com jstor.org",
    ),
    (
        "schools",
        "fr",
        "sorbonne-universite.fr universite-paris-saclay.fr u-bordeaux.fr univ-lyon1.fr
         univ-amu.fr univ-lille.fr unistra.fr univ-nantes.fr univ-rennes.fr
         univ-grenoble-alpes.fr sciencespo.fr polytechnique.edu ens.psl.eu cnrs.fr
         cned.fr onisep.fr parcoursup.gouv.fr lumni.fr reseau-canope.fr
         eduscol.education.fr ac-paris.fr ac-versailles.fr ac-lyon.fr
         uclouvain.be ulb.be unige.ch unil.ch umontreal.ca
         ulaval.ca maxicours.com schoolmouv.fr openclassrooms.com larousse.fr
         universalis.fr",
    ),
    (
        "public services",
        "en",
        "gov.uk usa.gov irs.gov ssa.gov usps.com canada.ca australia.gov.au europa.eu
         un.org unicef.org unesco.org redcross.org fda.gov ed.gov justice.gov
         police.uk royalmail.com tfl.gov.uk ons.gov.uk legislation.gov.uk
         citizensadvice.org.uk gov.scot nidirect.gov.uk weather.gov nasa.gov
         loc.gov archive.org",
    ),
    (
        "public services",
        "fr",
        "service-public.fr impots.gouv.fr caf.fr francetravail.fr laposte.fr
         education.gouv.fr interieur.gouv.fr justice.gouv.fr gouvernement.fr
         legifrance.gouv.fr ants.gouv.fr franceconnect.gouv.fr urssaf.fr msa.fr
         lassuranceretraite.fr info-retraite.fr meteofrance.com insee.fr cnil.fr
         defenseurdesdroits.fr vie-publique.fr data.gouv.fr sncf-connect.com ratp.fr
         belgium.be admin.ch quebec.ca",
    ),
];

fn corpus() -> impl Iterator<Item = (&'static str, &'static str, &'static str)> {
    SITES.iter().flat_map(|&(category, language, names)| {
        names
            .split_ascii_whitespace()
            .map(move |name| (category, language, name))
    })
}

#[test]
fn the_corpus_is_large_valid_and_bilingual() {
    let names: BTreeSet<_> = corpus().map(|(_, _, name)| name).collect();
    assert_eq!(names.len(), corpus().count(), "duplicate site");
    assert!(names.len() >= 300, "only {} sites", names.len());
    for name in names {
        assert!(Domain::parse(name).is_ok(), "{name}");
    }
    let groups: BTreeSet<_> = SITES.iter().map(|&(c, l, _)| (c, l)).collect();
    assert_eq!(groups.len(), 12, "six categories in two languages");
}

/// What the app ships, built from the source named in its attribution file.
const SHIPPED: &[u8] =
    include_bytes!("../../../apps/android/app/src/main/assets/adult-domains.bin");

#[test]
fn the_shipped_list_blocks_no_legitimate_site() {
    let list = DomainList::from_bytes(SHIPPED).expect("the shipped list cannot be read");
    assert!(list.len() > 70_000, "only {} entries", list.len());
    check(&list);
}

#[test]
#[ignore = "needs a list: set FOCUS_GUARD_LIST"]
fn the_list_blocks_no_legitimate_site() {
    let path = std::env::var("FOCUS_GUARD_LIST").expect("FOCUS_GUARD_LIST is not set");
    let text = std::fs::read_to_string(path).expect("cannot read the list");
    check(&DomainList::from_text(&text).list);
}

#[allow(clippy::expect_used)] // Test code, outside a #[test] function.
fn check(list: &DomainList) {
    let blocked: Vec<_> = corpus()
        .filter(|(_, _, name)| {
            // As a browser would ask for it, which also covers the bare name.
            let with_www = format!("www.{name}");
            list.covers(&Domain::parse(&with_www).expect("checked above"))
        })
        .collect();
    println!(
        "{} entries, {} sites checked, {} blocked",
        list.len(),
        corpus().count(),
        blocked.len()
    );
    assert!(blocked.is_empty(), "blocked: {blocked:#?}");
}
