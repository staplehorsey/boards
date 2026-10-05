(ns editor.spelling.packs
  "The dictionary packs spellchecking can load. Original: the language packs
  of app.spellcheck (CZd, main.js:455757): per language its name and the
  hunspell affix and dictionary files (plus extra word lists) the app serves.")

(def packs
  "Language code -> {:name :aff :dic :extra}."
  {"nl" {:name "Dutch" :aff "/s/dictionaries/nl/index_ce57e908cd5dfb9ed2edfc5cb94c7999.aff" :dic "/s/dictionaries/nl/index_8b1ed3cca056b13dddd25ca1a2f01919.dic"}
   "es-PA" {:name "Spanish (Panama)" :aff "/s/dictionaries/es-PA/index_c792fd5ddbc8b285af62d477d710a301.aff" :dic "/s/dictionaries/es-PA/index_40d05effb5550b4d8efd75e543863bd6.dic"}
   "pt" {:name "Portuguese" :aff "/s/dictionaries/pt/index_a9ca297026cff411d6323ab559e55c92.aff" :dic "/s/dictionaries/pt/index_3a5708d88a50db1b67715bbff6d97354.dic"}
   "en" {:name "English (US)" :aff "/s/dictionaries/en/index_f987898b4badcde74480cf193ca662f0.aff" :dic "/s/dictionaries/en/index_00d56677c7b5b5afcdefcbb2867b21cc.dic" :extra ["/s/dictionaries/extra/en-global_518c2d7921596738c86ddc5fbbd9dc4a.dic" "/s/dictionaries/extra/en-north-america_f96f989e1fb0acc2bebe2bc6dc48c6cd.dic"]}
   "es-AR" {:name "Spanish (Argentina)" :aff "/s/dictionaries/es-AR/index_e413288f991f538894ee9370e25c54c7.aff" :dic "/s/dictionaries/es-AR/index_d42e36da71341c52128499236c31add1.dic"}
   "es-HN" {:name "Spanish (Honduras)" :aff "/s/dictionaries/es-HN/index_5d17c80f5be007caa7dfd0eff2f7a6e7.aff" :dic "/s/dictionaries/es-HN/index_f4c826d4046aa117e0f1f38bcdf43353.dic"}
   "lv" {:name "Latvian" :aff "/s/dictionaries/lv/index_e80b474cf912021a24b38b23f22d8d53.aff" :dic "/s/dictionaries/lv/index_311e47a708b4fb8587bf04e280498f94.dic"}
   "lt" {:name "Lithuanian" :aff "/s/dictionaries/lt/index_6e5342ed8dcabba1a7d02f1ef41c876b.aff" :dic "/s/dictionaries/lt/index_6ab37a796d7b7b972a97b9713a03fe13.dic"}
   "sr" {:name "Serbian" :aff "/s/dictionaries/sr/index_c7d636d6303c6163d3656f67f397ea18.aff" :dic "/s/dictionaries/sr/index_29c8e5b1f4a6c27bdacd2705ba877f83.dic"}
   "ro" {:name "Romanian" :aff "/s/dictionaries/ro/index_a379ba8544119d15b10133e2e8a65a1a.aff" :dic "/s/dictionaries/ro/index_a0f3d15efcd9b4772605e8b627308a9f.dic"}
   "tr" {:name "Turkish" :aff "/s/dictionaries/tr/index_b6902073ebd6e651c9423ba26e7656f4.aff" :dic "/s/dictionaries/tr/index_5c12345b8560c9bda438bb59ff90360b.dic"}
   "it" {:name "Italian" :aff "/s/dictionaries/it/index_1dc135d15dd28f6ecefc88dc2f7ffa32.aff" :dic "/s/dictionaries/it/index_613080c01c75ceb003658d89b5e74eac.dic"}
   "el" {:name "Modern Greek" :aff "/s/dictionaries/el/index_f5d4b3cedf374c98ce3c0ef938b359d7.aff" :dic "/s/dictionaries/el/index_79b1748714d3ba0e5bee11990d379cc8.dic"}
   "en-AU" {:name "English (Australia)" :aff "/s/dictionaries/en-AU/index_1543207e5ac309651acd74229377971d.aff" :dic "/s/dictionaries/en-AU/index_78cab2048e2e995a13be26c5cffeda3d.dic" :extra ["/s/dictionaries/extra/en-global_518c2d7921596738c86ddc5fbbd9dc4a.dic" "/s/dictionaries/extra/en-commonwealth_accac09cbc276652f6b762e81de115a0.dic"]}
   "is" {:name "Icelandic" :aff "/s/dictionaries/is/index_6f4f89aca7af6230b92f1c1993cb1bd6.aff" :dic "/s/dictionaries/is/index_0ee55a34d9ec22022afae9570ad7af5d.dic"}
   "vi" {:name "Vietnamese" :aff "/s/dictionaries/vi/index_ba832464c42a9d8fa3c39c0852a97ff0.aff" :dic "/s/dictionaries/vi/index_4e9b22cad01a90d37da58fd216b70f7e.dic"}
   "es-CO" {:name "Spanish (Colombia)" :aff "/s/dictionaries/es-CO/index_3048c358c79ff4e68ec23e6a2493f489.aff" :dic "/s/dictionaries/es-CO/index_b07fc84c7680e52e270bf973e25c7e9b.dic"}
   "uk" {:name "Ukrainian" :aff "/s/dictionaries/uk/index_cb8048b395f95fd6551b9e876311f5e1.aff" :dic "/s/dictionaries/uk/index_fb4577ac15edfc94c5d46be512ab02d6.dic"}
   "pl" {:name "Polish" :aff "/s/dictionaries/pl/index_c9c354e4c36a89626469b112e7799ced.aff" :dic "/s/dictionaries/pl/index_bfb01fb4414f2e4aab994ee2f89daea0.dic"}
   "sv" {:name "Swedish" :aff "/s/dictionaries/sv/index_740b72d87b0fb6d6c1baa0da5fd35157.aff" :dic "/s/dictionaries/sv/index_fbc5dfe3afe747d719ab3a622628aff5.dic"}
   "es-BO" {:name "Spanish (Bolivia)" :aff "/s/dictionaries/es-BO/index_78bf2a936e29263dee919091642c3e4d.aff" :dic "/s/dictionaries/es-BO/index_4fdb09eec0270de6878aac383afe5660.dic"}
   "hr" {:name "Croatian" :aff "/s/dictionaries/hr/index_b2a08edd14dcd8d14f97d89d4bb647ef.aff" :dic "/s/dictionaries/hr/index_dd086998ee592cab1a448e32064432b1.dic"}
   "sl" {:name "Slovenian" :aff "/s/dictionaries/sl/index_aec81e85345a14a325865799751b7c95.aff" :dic "/s/dictionaries/sl/index_e419864200b74f124e9447b6b525ed7f.dic"}
   "fr" {:name "French" :aff "/s/dictionaries/fr/index_63e536bb9e5dbaf12a24ae1b134dea04.aff" :dic "/s/dictionaries/fr/index_4fe4862b4c510ffd2a9bb3c66482129e.dic"}
   "nn" {:name "Norwegian Nynorsk" :aff "/s/dictionaries/nn/index_aad7a5a5ae3a473a7111c2fe44855b9c.aff" :dic "/s/dictionaries/nn/index_5f5f8eaa33b95b8616780d74cc88494e.dic"}
   "es-PE" {:name "Spanish (Peru)" :aff "/s/dictionaries/es-PE/index_14317747d069f7e2e95c89d1c955b2d7.aff" :dic "/s/dictionaries/es-PE/index_5a2b4df2e5c44f327fe0be6d417cb575.dic"}
   "es-EC" {:name "Spanish (Ecuador)" :aff "/s/dictionaries/es-EC/index_28817d6a0b0243ad66c5ec63166ca23a.aff" :dic "/s/dictionaries/es-EC/index_a101eb8b949e0ac2e82ef12c20868427.dic"}
   "de-CH" {:name "German (Switzerland)" :aff "/s/dictionaries/de-CH/index_e4a9672f6c40a202159bc3533f938dcd.aff" :dic "/s/dictionaries/de-CH/index_942f5a12bf7e60a6c26e6e38290761d7.dic"}
   "da" {:name "Danish" :aff "/s/dictionaries/da/index_e056a2072dcb424364bb54f373230fa9.aff" :dic "/s/dictionaries/da/index_8ab740c33f68d94847ae7f0e9590fd84.dic"}
   "hu" {:name "Hungarian" :aff "/s/dictionaries/hu/index_6a2aefe416686c0c30a18fe88307e9e8.aff" :dic "/s/dictionaries/hu/index_e2bdae060e1f689f5628f788c07ab032.dic"}
   "de" {:name "German" :aff "/s/dictionaries/de/index_b1d51c32e62ed4a0bfce8f8f3561326d.aff" :dic "/s/dictionaries/de/index_671138c802b93ca2abdb5e802105d9ff.dic"}
   "es-SV" {:name "Spanish (El Salvador)" :aff "/s/dictionaries/es-SV/index_678d089cf1719afbd782e4274bcc0306.aff" :dic "/s/dictionaries/es-SV/index_be13c9e6acb265f4ba86954dc93da22d.dic"}
   "nb" {:name "Norwegian Bokmål" :aff "/s/dictionaries/nb/index_7d7eb1ad53addf546e404b7769ecde04.aff" :dic "/s/dictionaries/nb/index_c9b4c5cd2af8ddf9f05fb0ca4d125d52.dic"}
   "ru" {:name "Russian" :aff "/s/dictionaries/ru/index_8f3a4814928074cf3711abe2267d46a4.aff" :dic "/s/dictionaries/ru/index_f9c070027d61cd8ec408909f6489c0dd.dic"}
   "sk" {:name "Slovak" :aff "/s/dictionaries/sk/index_ec278219d190760df93b5f5406698310.aff" :dic "/s/dictionaries/sk/index_2de98255701f0607cc704b7ae7e19a03.dic"}
   "ga" {:name "Irish" :aff "/s/dictionaries/ga/index_a20a5dbd8c7b90afcc1d7c4f35359e90.aff" :dic "/s/dictionaries/ga/index_4c76748014e35e62a2a5d5847fd331a1.dic"}
   "es-MX" {:name "Spanish (Mexico)" :aff "/s/dictionaries/es-MX/index_725ffe48a5f5cdaa133976bed162b5f5.aff" :dic "/s/dictionaries/es-MX/index_a9e4e1f0fe83a457e0c050c174b84ab2.dic"}
   "es-CR" {:name "Spanish (Costa Rica)" :aff "/s/dictionaries/es-CR/index_d681b88d365f737d1fd638633845a472.aff" :dic "/s/dictionaries/es-CR/index_aec79800dba64ce12d2aecd6cbe22de0.dic"}
   "es-UY" {:name "Spanish (Uruguay)" :aff "/s/dictionaries/es-UY/index_54778f89b9599fb940e90d375f555e95.aff" :dic "/s/dictionaries/es-UY/index_35ac06bd5667399d5c9f025628286570.dic"}
   "es" {:name "Spanish" :aff "/s/dictionaries/es/index_7d0f01091cadf5cf99f3468e49b2a5c6.aff" :dic "/s/dictionaries/es/index_1f75cf17f2373eba57e67d8f19e35590.dic"}
   "sv-FI" {:name "Swedish (Finland)" :aff "/s/dictionaries/sv-FI/index_e5c5fb27dcd7b4cef258d543e8cca962.aff" :dic "/s/dictionaries/sv-FI/index_342256a9fbc89ff76d8b757ce40b9d2a.dic"}
   "es-CL" {:name "Spanish (Chile)" :aff "/s/dictionaries/es-CL/index_3b3993e915aff402726733991389e400.aff" :dic "/s/dictionaries/es-CL/index_d5c6105c791ca8bb731c18684cb2291a.dic"}
   "lb" {:name "Luxembourgish" :aff "/s/dictionaries/lb/index_a45a6f460330f60e97409671e13ced04.aff" :dic "/s/dictionaries/lb/index_a802a400d911a07645fa49a8e7f3832d.dic"}
   "de-AT" {:name "German (Austria)" :aff "/s/dictionaries/de-AT/index_1ce2e9bad4e54efe903deecb01272272.aff" :dic "/s/dictionaries/de-AT/index_6c66ee7ad0cd38f91e2b78a51b1272d1.dic"}
   "en-CA" {:name "English (Canada)" :aff "/s/dictionaries/en-CA/index_2e4fb9a2c2deffac6461f1892dfc34d1.aff" :dic "/s/dictionaries/en-CA/index_a10568b20f12ab7e36f27f9d8175569c.dic" :extra ["/s/dictionaries/extra/en-global_518c2d7921596738c86ddc5fbbd9dc4a.dic" "/s/dictionaries/extra/en-north-america_f96f989e1fb0acc2bebe2bc6dc48c6cd.dic"]}
   "en-GB" {:name "English (United Kingdom)" :aff "/s/dictionaries/en-GB/index_810c958afc1de69dde269fdeea5bd6d8.aff" :dic "/s/dictionaries/en-GB/index_568c5652b731d28031f138cd1bae1293.dic" :extra ["/s/dictionaries/extra/en-global_518c2d7921596738c86ddc5fbbd9dc4a.dic" "/s/dictionaries/extra/en-commonwealth_accac09cbc276652f6b762e81de115a0.dic"]}
   "sr-Latn" {:name "Serbian (Latin script)" :aff "/s/dictionaries/sr-Latn/index_6702de76a81226eb2164bbdfbf3e982b.aff" :dic "/s/dictionaries/sr-Latn/index_2ac05892d6733bdaf724fef795fc0667.dic"}
   "cs" {:name "Czech" :aff "/s/dictionaries/cs/index_2a622502442a9cd572352f1250b28484.aff" :dic "/s/dictionaries/cs/index_55ab88a3e057fc73d2d2284405a047e9.dic"}
   "es-DO" {:name "Spanish (Dominican Republic)" :aff "/s/dictionaries/es-DO/index_0a6da3d6f9bbd5455f4799e0e25909ef.aff" :dic "/s/dictionaries/es-DO/index_9bfe66493fbf3162399d1414735dc33a.dic"}
   "es-GT" {:name "Spanish (Guatemala)" :aff "/s/dictionaries/es-GT/index_11b07f361149b570b4a625a84bb79e13.aff" :dic "/s/dictionaries/es-GT/index_b6baf1c5e820611da055b381d1b07c9c.dic"}
   "en-ZA" {:name "English (South Africa)" :aff "/s/dictionaries/en-ZA/index_106d28e439cdb5626ff7bbd43fb8964e.aff" :dic "/s/dictionaries/en-ZA/index_3eac02b22290ce17ddcb6f82a9777f2b.dic" :extra ["/s/dictionaries/extra/en-global_518c2d7921596738c86ddc5fbbd9dc4a.dic" "/s/dictionaries/extra/en-commonwealth_accac09cbc276652f6b762e81de115a0.dic"]}
   "bg" {:name "Bulgarian" :aff "/s/dictionaries/bg/index_ce55341d8bc5fdddf3590ad785ae07ae.aff" :dic "/s/dictionaries/bg/index_3a8bff5debb001b5f2624964b03ce658.dic"}
   "ko" {:name "Korean" :aff "/s/dictionaries/ko/index_71446b915dfbff364af8d423aafe6f65.aff" :dic "/s/dictionaries/ko/index_e7a5c82a8a98b8cbec98e3e83eefdb34.dic"}
   "es-PR" {:name "Spanish (Puerto Rico)" :aff "/s/dictionaries/es-PR/index_3f4cb2cad5eb53747688c7a01aee0db8.aff" :dic "/s/dictionaries/es-PR/index_42ccc5e3c00b45dcf73c2a2396e153d0.dic"}
   "pt-PT" {:name "Portuguese (Portugal)" :aff "/s/dictionaries/pt-PT/index_9b8ca88757ffd3edeae1129b39685148.aff" :dic "/s/dictionaries/pt-PT/index_e89860f478824810f31ce26ff8555c6e.dic"}
   "he" {:name "Hebrew" :aff "/s/dictionaries/he/index_5c134f1b574e03f3bafa45c11dd3282d.aff" :dic "/s/dictionaries/he/index_a0df69678b802fe2120bcbbd0a5d7973.dic"}
   "gd" {:name "Scottish Gaelic" :aff "/s/dictionaries/gd/index_1cdcd5b1fee842a43a56ee512176e0f4.aff" :dic "/s/dictionaries/gd/index_e720f6fb8d6dd3e1cd63fd1e4b360d11.dic"}})
