package com.onpath.app.search

/**
 * Names of the world's countries in German, English and Italian, with everyday names („Kap Verde“, „Holland“) and some in
 * the country's own language: a country typed in the search counts as a word that fits ([SearchRanking.textMatch]). One
 * table for the app and the planner, so both rank the same: the planner's engine has no country names of its own, and
 * neither Java nor `Intl.DisplayNames` knows the everyday ones (both say „Cabo Verde“).
 */
object Countries {
    /** The words of the country's names ([SearchText.tokens]); none for an unknown code. */
    fun words(cc: String?): List<String> = cc?.let { byCode[it.uppercase()] }.orEmpty()

    /** Little words that name no country. */
    private val SMALL = setOf("und", "and", "ed", "e", "di", "del", "della", "of", "the", "st", "ras")

    private val byCode: Map<String, List<String>> by lazy {
        TABLE.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.associate { row ->
            val names = row.split('|')
            names[0] to names.drop(1).flatMap { SearchText.tokens(it) }.distinct().filter { it !in SMALL }
        }
    }

    /** „code|name|name…“, parted by „;“ or a line end. */
    private const val TABLE = """
        AD|Andorra;AE|Vereinigte Arabische Emirate|United Arab Emirates|Emirati Arabi Uniti|Emirate|Emirates|UAE;AF|Afghanistan
        AG|Antigua und Barbuda|Antigua & Barbuda|Antigua e Barbuda;AI|Anguilla;AL|Albanien|Albania;AM|Armenien|Armenia;AO|Angola
        AQ|Antarktis|Antarctica|Antartide;AR|Argentinien|Argentina;AS|Amerikanisch-Samoa|American Samoa|Samoa americane
        AT|Österreich|Austria|Autriche;AU|Australien|Australia;AW|Aruba;AX|Ålandinseln|Åland Islands|Isole Åland
        AZ|Aserbaidschan|Azerbaijan|Azerbaigian
        BA|Bosnien und Herzegowina|Bosnia & Herzegovina|Bosnia ed Erzegovina|Bosnia and Herzegovina;BB|Barbados
        BD|Bangladesch|Bangladesh;BE|Belgien|Belgium|Belgio|België|Belgique;BF|Burkina Faso;BG|Bulgarien|Bulgaria;BH|Bahrain|Bahrein
        BI|Burundi;BJ|Benin;BL|St. Barthélemy|Saint-Barthélemy;BM|Bermuda;BN|Brunei Darussalam|Brunei;BO|Bolivien|Bolivia
        BQ|Karibische Niederlande|Caribbean Netherlands|Caraibi olandesi;BR|Brasilien|Brazil|Brasile;BS|Bahamas;BT|Bhutan
        BV|Bouvetinsel|Bouvet Island|Isola Bouvet;BW|Botsuana|Botswana;BY|Belarus|Bielorussia|Weißrussland;BZ|Belize;CA|Kanada|Canada
        CC|Kokosinseln|Cocos (Keeling) Islands|Isole Cocos (Keeling);CD|Kongo-Kinshasa|Congo - Kinshasa|Demokratische Republik Kongo
        CF|Zentralafrikanische Republik|Central African Republic|Repubblica Centrafricana
        CG|Kongo-Brazzaville|Congo - Brazzaville|Congo-Brazzaville;CH|Schweiz|Switzerland|Svizzera|Suisse|Svizra
        CI|Côte d’Ivoire|Costa d’Avorio|Elfenbeinküste|Ivory Coast;CK|Cookinseln|Cook Islands|Isole Cook;CL|Chile|Cile
        CM|Kamerun|Cameroon|Camerun;CN|China|Cina;CO|Kolumbien|Colombia;CR|Costa Rica;CU|Kuba|Cuba
        CV|Cabo Verde|Cape Verde|Capo Verde|Kap Verde;CW|Curaçao;CX|Weihnachtsinsel|Christmas Island|Isola Christmas
        CY|Zypern|Cyprus|Cipro;CZ|Tschechien|Czechia|Cechia|Tschechische Republik|Česko|Czech Republic
        DE|Deutschland|Germany|Germania|Allemagne;DJ|Dschibuti|Djibouti|Gibuti;DK|Dänemark|Denmark|Danimarca|Danmark;DM|Dominica
        DO|Dominikanische Republik|Dominican Republic|Repubblica Dominicana;DZ|Algerien|Algeria;EC|Ecuador;EE|Estland|Estonia
        EG|Ägypten|Egypt|Egitto;EH|Westsahara|Western Sahara|Sahara occidentale;ER|Eritrea;ES|Spanien|Spain|Spagna|España
        ET|Äthiopien|Ethiopia|Etiopia;FI|Finnland|Finland|Finlandia|Suomi;FJ|Fidschi|Fiji|Figi
        FK|Falklandinseln|Falkland Islands|Isole Falkland;FM|Mikronesien|Micronesia;FO|Färöer|Faroe Islands|Isole Fær Øer
        FR|Frankreich|France|Francia;GA|Gabun|Gabon
        GB|Vereinigtes Königreich|United Kingdom|Regno Unito|Großbritannien|Great Britain|Gran Bretagna|UK|England|Schottland|Scotland|Wales
        GD|Grenada;GE|Georgien|Georgia;GF|Französisch-Guayana|French Guiana|Guyana Francese;GG|Guernsey;GH|Ghana
        GI|Gibraltar|Gibilterra;GL|Grönland|Greenland|Groenlandia;GM|Gambia;GN|Guinea;GP|Guadeloupe|Guadalupa
        GQ|Äquatorialguinea|Equatorial Guinea|Guinea Equatoriale;GR|Griechenland|Greece|Grecia
        GS|Südgeorgien und die Südlichen Sandwichinseln|South Georgia & South Sandwich Islands|Georgia del Sud e Sandwich Australi
        GT|Guatemala;GU|Guam;GW|Guinea-Bissau;GY|Guyana;HK|Sonderverwaltungsregion Hongkong|Hong Kong SAR China|RAS di Hong Kong
        HM|Heard und McDonaldinseln|Heard & McDonald Islands|Isole Heard e McDonald;HN|Honduras;HR|Kroatien|Croatia|Croazia|Hrvatska
        HT|Haiti;HU|Ungarn|Hungary|Ungheria|Magyarország;ID|Indonesien|Indonesia;IE|Irland|Ireland|Irlanda|Éire;IL|Israel|Israele
        IM|Isle of Man|Isola di Man;IN|Indien|India
        IO|Britisches Territorium im Indischen Ozean|British Indian Ocean Territory|Territorio britannico dell’Oceano Indiano
        IQ|Irak|Iraq;IR|Iran;IS|Island|Iceland|Islanda|Ísland;IT|Italien|Italy|Italia|Italie;JE|Jersey;JM|Jamaika|Jamaica|Giamaica
        JO|Jordanien|Jordan|Giordania;JP|Japan|Giappone;KE|Kenia|Kenya;KG|Kirgisistan|Kyrgyzstan|Kirghizistan
        KH|Kambodscha|Cambodia|Cambogia;KI|Kiribati;KM|Komoren|Comoros|Comore
        KN|St. Kitts und Nevis|St. Kitts & Nevis|Saint Kitts e Nevis;KP|Nordkorea|North Korea|Corea del Nord
        KR|Südkorea|South Korea|Corea del Sud;KW|Kuwait;KY|Kaimaninseln|Cayman Islands|Isole Cayman
        KZ|Kasachstan|Kazakhstan|Kazakistan;LA|Laos;LB|Libanon|Lebanon|Libano;LC|St. Lucia|Saint Lucia;LI|Liechtenstein;LK|Sri Lanka
        LR|Liberia;LS|Lesotho;LT|Litauen|Lithuania|Lituania;LU|Luxemburg|Luxembourg|Lussemburgo;LV|Lettland|Latvia|Lettonia
        LY|Libyen|Libya|Libia;MA|Marokko|Morocco|Marocco;MC|Monaco;MD|Republik Moldau|Moldova|Moldavia;ME|Montenegro
        MF|St. Martin|Saint Martin;MG|Madagaskar|Madagascar;MH|Marshallinseln|Marshall Islands|Isole Marshall
        MK|Nordmazedonien|North Macedonia|Macedonia del Nord|Mazedonien;ML|Mali;MM|Myanmar|Myanmar (Burma)|Myanmar (Birmania)
        MN|Mongolei|Mongolia;MO|Sonderverwaltungsregion Macau|Macao SAR China|RAS di Macao
        MP|Nördliche Marianen|Northern Mariana Islands|Isole Marianne settentrionali;MQ|Martinique|Martinica;MR|Mauretanien|Mauritania
        MS|Montserrat;MT|Malta;MU|Mauritius;MV|Malediven|Maldives|Maldive;MW|Malawi;MX|Mexiko|Mexico|Messico;MY|Malaysia
        MZ|Mosambik|Mozambique|Mozambico;NA|Namibia;NC|Neukaledonien|New Caledonia|Nuova Caledonia;NE|Niger
        NF|Norfolkinsel|Norfolk Island|Isola Norfolk;NG|Nigeria;NI|Nicaragua
        NL|Niederlande|Netherlands|Paesi Bassi|Holland|Nederland|Olanda;NO|Norwegen|Norway|Norvegia|Norge;NP|Nepal;NR|Nauru;NU|Niue
        NZ|Neuseeland|New Zealand|Nuova Zelanda;OM|Oman;PA|Panama;PE|Peru|Perù
        PF|Französisch-Polynesien|French Polynesia|Polinesia francese;PG|Papua-Neuguinea|Papua New Guinea|Papua Nuova Guinea
        PH|Philippinen|Philippines|Filippine;PK|Pakistan;PL|Polen|Poland|Polonia|Polska
        PM|St. Pierre und Miquelon|St. Pierre & Miquelon|Saint-Pierre e Miquelon;PN|Pitcairninseln|Pitcairn Islands|Isole Pitcairn
        PR|Puerto Rico|Portorico;PS|Palästinensische Autonomiegebiete|Palestinian Territories|Territori palestinesi
        PT|Portugal|Portogallo;PW|Palau;PY|Paraguay;QA|Katar|Qatar;RE|Réunion|Riunione;RO|Rumänien|Romania|România;RS|Serbien|Serbia
        RU|Russland|Russia;RW|Ruanda|Rwanda;SA|Saudi-Arabien|Saudi Arabia|Arabia Saudita;SB|Salomonen|Solomon Islands|Isole Salomone
        SC|Seychellen|Seychelles;SD|Sudan;SE|Schweden|Sweden|Svezia|Sverige;SG|Singapur|Singapore;SH|St. Helena|Sant’Elena
        SI|Slowenien|Slovenia|Slovenija;SJ|Spitzbergen und Jan Mayen|Svalbard & Jan Mayen|Svalbard e Jan Mayen
        SK|Slowakei|Slovakia|Slovacchia|Slovensko;SL|Sierra Leone;SM|San Marino;SN|Senegal;SO|Somalia;SR|Suriname
        SS|Südsudan|South Sudan|Sud Sudan;ST|São Tomé und Príncipe|São Tomé & Príncipe|São Tomé e Príncipe;SV|El Salvador
        SX|Sint Maarten;SY|Syrien|Syria|Siria;SZ|Eswatini|eSwatini|Swasiland|Swaziland
        TC|Turks- und Caicosinseln|Turks & Caicos Islands|Isole Turks e Caicos;TD|Tschad|Chad|Ciad
        TF|Französische Süd- und Antarktisgebiete|French Southern Territories|Terre australi francesi;TG|Togo;TH|Thailand|Thailandia
        TJ|Tadschikistan|Tajikistan|Tagikistan;TK|Tokelau;TL|Timor-Leste|Timor Est|Osttimor|East Timor;TM|Turkmenistan
        TN|Tunesien|Tunisia;TO|Tonga;TR|Türkei|Türkiye|Turchia|Turkey;TT|Trinidad und Tobago|Trinidad & Tobago|Trinidad e Tobago
        TV|Tuvalu;TW|Taiwan;TZ|Tansania|Tanzania;UA|Ukraine|Ucraina;UG|Uganda
        UM|Amerikanische Überseeinseln|U.S. Outlying Islands|Isole Minori Esterne degli Stati Uniti
        US|Vereinigte Staaten|United States|Stati Uniti|USA|Amerika|America;UY|Uruguay;UZ|Usbekistan|Uzbekistan
        VA|Vatikanstadt|Vatican City|Città del Vaticano
        VC|St. Vincent und die Grenadinen|St. Vincent & Grenadines|Saint Vincent e Grenadine;VE|Venezuela
        VG|Britische Jungferninseln|British Virgin Islands|Isole Vergini Britanniche
        VI|Amerikanische Jungferninseln|U.S. Virgin Islands|Isole Vergini Americane;VN|Vietnam;VU|Vanuatu
        WF|Wallis und Futuna|Wallis & Futuna|Wallis e Futuna;WS|Samoa;YE|Jemen|Yemen;YT|Mayotte;ZA|Südafrika|South Africa|Sudafrica
        ZM|Sambia|Zambia;ZW|Simbabwe|Zimbabwe
    """
}
