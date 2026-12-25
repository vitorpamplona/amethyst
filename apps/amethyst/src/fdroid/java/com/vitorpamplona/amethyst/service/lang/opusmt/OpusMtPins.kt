/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.service.lang.opusmt

/**
 * The exact files each catalog model downloads: the Hugging Face commit they are fetched from
 * (`resolve/<commit>/`, so a later push to the repo can't change them) and the size and SHA-256
 * every file must have before it is kept. Taken from the Hugging Face API (`/api/models/<repo>/
 * revision/main?blobs=true`, LFS SHA-256 for the ONNX files) and the downloaded files themselves.
 */
internal object OpusMtPins {
    private fun pin(
        commit: String,
        sourceSpm: Pair<Long, String>,
        vocab: Pair<Long, String>,
        encoder: Pair<Long, String>,
        decoder: Pair<Long, String>,
    ) = OpusMtCatalog.Pin(
        commit,
        listOf(
            OpusMtCatalog.ModelFile(OpusMtCatalog.SOURCE_SPM, sourceSpm.first, sourceSpm.second),
            OpusMtCatalog.ModelFile(OpusMtCatalog.VOCAB, vocab.first, vocab.second),
            OpusMtCatalog.ModelFile("onnx/" + OpusMtCatalog.ENCODER, encoder.first, encoder.second),
            OpusMtCatalog.ModelFile("onnx/" + OpusMtCatalog.DECODER, decoder.first, decoder.second),
        ),
    )

    val byRepo: Map<String, OpusMtCatalog.Pin> =
        mapOf(
            "Xenova/opus-mt-ROMANCE-en" to
                pin(
                    "f60feaabe8bb435a5871e7702b25f53a01e770f8",
                    800087L to "baeab21ec00d0b490382b82499ef0348235c5a8e75de28aec8290adf62b007c4",
                    1590308L to "32c8eeec099b448425a7da4e09ec10acbe424a733780c9bcec2062846f03e706",
                    52899741L to "13750ba31ee80c88f6bbb28aa03320674c50394efb95f791d5c4f5c8894232bf",
                    60212803L to "5c0d95a8072a463c747343cf25ac9b4a17e9a90e08131e7efab12691ca13c979",
                ),
            "Xenova/opus-mt-af-en" to
                pin(
                    "0eba4e40af86c6ad316a58fc9a7ed1134b05fd90",
                    826387L to "2c0775610306d171b4f98a32f28024d0b24927d42c305fdb72d03c551908280d",
                    1435344L to "775116db1e1b3b684a4e40986e8bdbe77708d43c82a111f5aa8791c86fcafbbf",
                    49031070L to "2c368395d19937152ee8ff9f6f04be1a4101acdd84293ffb7c414958a2ab8ead",
                    56313908L to "78be35401aa8c7ccd0598395a0642bfcd7b441cbdfdc47aa02dd60e4ab2a9d2b",
                ),
            "Xenova/opus-mt-ar-en" to
                pin(
                    "09c7556866400dcc53562ba8d7035119e7d9a2c1",
                    917407L to "484f7210e5f4466f7e5b99b660717c6ef2a6f90746196daba507795b69dc02a2",
                    2257246L to "87b78c097c331672ca22a522c3ba24c5dc2cdff90495dcb52cf742635439a3a0",
                    51790238L to "d9b0d612acff86cf87634b49bda566d1ef39b312837de549786ea18fecefc708",
                    59094632L to "cdb25ae736afe9d48035b0ea311ab4b25f315810fab7f3c6f6cb0d8d87af35fa",
                ),
            "Xenova/opus-mt-cs-en" to
                pin(
                    "c9f7336d1cf49ba5b7a412cba3b86999fa781716",
                    829548L to "a2e6d98cdd54d80ad404ad493a7755e723c8d619e998840eba682e3e3fe25e33",
                    1721470L to "47ef94974271468a6d5dfddd40db2c5251ff5bfccb8b9fe4eee17ed28ed3e663",
                    51623838L to "df08c5a2382cf5a801862f5bc8064cfa5665442db8e7a560d6e580a3d2222e4c",
                    58926932L to "811d43692ec5d65ff1dd9da69044b68cb867d225346f912309cd2be834115e66",
                ),
            "Xenova/opus-mt-da-de" to
                pin(
                    "3784087953108e4ee9957c8f9eff11c0bf0cabda",
                    819575L to "b2eaec1a41aba5bdcf1f3e83b8fc96bb8d495b7a386d39a3a2673ebb65481afb",
                    1447826L to "9989094a7d33efae88ae477b62a0ddd89738fc5001e138245c28b385aa15cc67",
                    48817054L to "0bbf838773593709233f3fd99a63b0cffaf2a6f7e51d9ab38b060796b39fa810",
                    56098220L to "4d1da147fbe5627314ef69128bde6e9a2fa88e62cc26d2c8182b292e6667aa57",
                ),
            "Xenova/opus-mt-da-en" to
                pin(
                    "6496d5e47a016552357be8f06294096609256ac4",
                    819654L to "c97d12d35fe411947392d927f0be14985e2ea0e5cf258164db7f37780563ca15",
                    1499868L to "c329aacdc29f1f83df0a4d32ded5858405cccb3ff45558fb2dd0f07d04ad558b",
                    49791389L to "0c4522c24f540c82a3e5ae58a079a9919448adf23798142a1821f189646715d7",
                    57080167L to "871e5ed856e41b95f1a7b32ff4cdb683e1092963bf2300d502298a1fcb4fb0ed",
                ),
            "Xenova/opus-mt-de-en" to
                pin(
                    "399dfd68706739fffd503f876093e455ae268a06",
                    796845L to "bbd1f495eea99c8e21ae086d9146e0fa7b096c3dfdd9ba07ab8b631889df5c9b",
                    1389436L to "d5acea957b265a78554999144459c5e391e0df525864edc8287bc090290baa44",
                    49366942L to "4cedda8f8c89b72a42b3c6cd1e7a27f2de24457093e3bf80cb3e46829641fcd8",
                    56652404L to "4712800584b2d77c2f9e620bf29523e2b20b62f65ade5011ee01780e2b0ea5d3",
                ),
            "Xenova/opus-mt-de-es" to
                pin(
                    "d339419ee3bda301bdcd00249d4436b74664ee7e",
                    828663L to "4c6cf9cacbfbf82db361e3e07df76172cce7d1ef683d4e7d090349c84246caf0",
                    1588376L to "d5789816a8a925181ad70fd1c452cd48d6658040e74208512ce18eee55e8e1f9",
                    51005342L to "54a64cdcdef126647fe4922b33744f6643982084ee0a58b6d441bec5d17f7deb",
                    58303604L to "8b426d5cafcc60359eeb3577d4becd021be84c4a9eefabef811a6b0dd10e0082",
                ),
            "Xenova/opus-mt-de-fr" to
                pin(
                    "e783da03d247c4d16778e938530e9b5d7bd1523d",
                    827737L to "965802053f4a59f81d48283bd1160ed49950124891f8f532d98945de4f5e58eb",
                    1586444L to "d17e2f6f5ab525264096f440f74a0a4656af422b8617e58bd2202ea0c283e3f9",
                    50929565L to "90cba5278e60ad6be15594760e718135640185b041d5706cba7762ece724d489",
                    58227235L to "2b834e8f8fc9c5159c36127fca1126224299848e04b8aa1f2936255ba339f435",
                ),
            "Xenova/opus-mt-en-ROMANCE" to
                pin(
                    "9d2ba69ac80c8e8453c3d9a1e2323a0e7b8ca3cd",
                    779155L to "b1f89e7b05828846baf19109a61029a36838f1c4f3defc218e6aee0ee2787864",
                    1587364L to "d9c3b6b01d3a9c9403befa60fd17e4a50dc4929698e3d6b9c2e7f066a9d1f041",
                    52899742L to "b4ddfd9338ba3d7c6b9c2d1410ed94fb7e06741226918cef6148031101bbd019",
                    60212804L to "b5f6d442da7fa69f9d500df90373d2fdca4f799c43696b41888353b5c3c8eb13",
                ),
            "Xenova/opus-mt-en-af" to
                pin(
                    "3d48312617d092d77cb5aef9f9e9636ad639dd8d",
                    819272L to "c32b593efa15f5e22d81934adb3a44fbfa0b6bfc112a2a62ffb1b3c4c164ef33",
                    1435344L to "775116db1e1b3b684a4e40986e8bdbe77708d43c82a111f5aa8791c86fcafbbf",
                    49031070L to "c29f3691405596f3dc2862ddfff435305e0be5ff5c2d027abdf41b0e1384fdd5",
                    56313908L to "683c221cb12e509fa2e0b6e55c1c6b52c936cd0979b52958dd31961836cd15b2",
                ),
            "Xenova/opus-mt-en-ar" to
                pin(
                    "034a684356c19021a187cda4d7f823298b913921",
                    801074L to "81ac8f4d4ee271f4109eac67560a31f9c2d555463ba5eb95c32c6deee8ae819d",
                    2243581L to "8b74af9e4c1ec122b8d06362db6c38795e10ca2b0156b2110cf08d4716744b76",
                    51773854L to "53c354d87ced44b39085fe8a46a25f09ea4578d442dbce9663f3977228f8a04e",
                    59078120L to "c0e553b0c26611780c70417c9b4c1ca7169e9cdb18ba9e649197efb017af9f02",
                ),
            "Xenova/opus-mt-en-cs" to
                pin(
                    "ed163ca109a93297e2f055eb3397bd33230141ad",
                    788721L to "8cb772d24cbd559a9e0c5dfd4726e1201b07497af59189f107dd812bff1909e7",
                    1721470L to "47ef94974271468a6d5dfddd40db2c5251ff5bfccb8b9fe4eee17ed28ed3e663",
                    51623838L to "5ca546c92abb310fc14e5dcfc421252a83b1595ca91d117cac9afda7ab7d7c38",
                    58926932L to "a56fdbde5ee225f0e318cad4a1dae98a4831b8f283a2128e72353849a7f614f6",
                ),
            "Xenova/opus-mt-en-da" to
                pin(
                    "33862dc071a5cc43e821e60742553c501c587e77",
                    788462L to "08d1d21ea3f6f80f06484db753c1a60238b2acfe4aa0fafd496be869857f697f",
                    1499868L to "c329aacdc29f1f83df0a4d32ded5858405cccb3ff45558fb2dd0f07d04ad558b",
                    49791390L to "0b607addd3d4eb4ab6560cbcdac6f0018bf90b52eee2069412ba9f4a2e00f2f6",
                    57080168L to "0e612107b64044539d273234c9baeea724f47d0523156443426cc781bc9834d0",
                ),
            "Xenova/opus-mt-en-de" to
                pin(
                    "1ca130c44c4c5441ef16d48aae521a424ab644f7",
                    768489L to "678f2a1177d8389f67b66299762dcc4fc567e89b07e212ba91b0c56daecf47ce",
                    1389436L to "d5acea957b265a78554999144459c5e391e0df525864edc8287bc090290baa44",
                    49366942L to "15834b45fabd2dfb8c6c029b3ca3e7289aeefd90ece798ce42bcf548d1bd3b8d",
                    56652404L to "8b46a825964cdd182fe47cc780f0fb87d357eae1f47cf20aa63c1c09be5b510c",
                ),
            "Xenova/opus-mt-en-es" to
                pin(
                    "4b002a4c7edd54a7ced58877258b87f7efd3f892",
                    801636L to "4dd547c24816a335e7b0b2e63376a8f1b3cbfc671eda5ab808dd44fdadaa8791",
                    1720044L to "b074b4cca0036ade5a39ea97faabd534e1015482c480fc2cb02c6481983eb163",
                    52899742L to "03434edd1147e6c49e22066e9dc5888235e99cc35a6711d1c4ea5b06455d5da9",
                    60212804L to "58ee5ddd6e22d1693d8722b90c1486afb93700a4376cf28fd74175052ad530ae",
                ),
            "Xenova/opus-mt-en-fi" to
                pin(
                    "4e5799273dbd7cce94c1e99cc9d3acb9f191b8eb",
                    803110L to "412535c7eb38271082f86d9574881af46057dddaf17be876da8021557104a488",
                    1722260L to "5b96eb2965f1f9e0d52408bf83bfa113b3ae32cefd1f6d4f8529966db5938ad1",
                    52899742L to "874d962be7b3d5dadae3e98a156b2df0344febaa17809f6f0411ce23a59ff4c3",
                    60212804L to "58759988d510656029ef9ea744efdda9fd66dbfb689333abe7fb29bca7b239f3",
                ),
            "Xenova/opus-mt-en-fr" to
                pin(
                    "28726206f80896b90035bd99cccd5cc1e151f916",
                    778395L to "173e9f493a668fe396d599e28d414a201193094e6ffd7a4678e5aab0f6d3d838",
                    1458196L to "f2ba9c69ae20f96b8bd821239a9152be422394f980350b77907cffc183db5f2d",
                    50090398L to "0a81bdba62f53223740a8c6c6f58e716eba8ea1f92dfa569caf27ed5e3b6a0f7",
                    57381512L to "333b244bce16023df04541c8cf9fd60aec9b0569da393c4b831d561897b0bda8",
                ),
            "Xenova/opus-mt-en-hi" to
                pin(
                    "7aad72006a1588a9c3485ed6203aed99eebbc872",
                    812240L to "fd4e951487aed00bae6a6c2ee4ef5d8d1db05fd098b19b608046c9334b58d24d",
                    2221738L to "be02f5dfb85054d4f25089f6b347b69d32e98ed4c3d181ed0c789904eb1e3d3b",
                    51337630L to "3045cd6eaf06db96cff853204d6f0ffeb0c5af238a4f5a87a19fcaa94f7493c4",
                    58638488L to "8baba43a14b15ca4543d30ab36e7d34f2e516fb9af7e0b83b77a5e6a6f66d198",
                ),
            "Xenova/opus-mt-en-hu" to
                pin(
                    "1b7df958c1bd8f094eff1ce76d536468923ed7e3",
                    792289L to "13cc9fb7021c19589da645e49efe801ac51e9563db22da262156903ddb98cea6",
                    1690844L to "a298c9bcefb63d18f091ef18d674a6b78a424b910aa6c0df1698dfbb3fb79252",
                    51630494L to "f78d4af0a91fc534b0d0267e85fc7164d326a7b8fb18f46472e2f70d443230af",
                    58933640L to "b9d9f644444b8cf89aa24e8c4347d247537a25d8d850919843082ce7f44ea9ee",
                ),
            "Xenova/opus-mt-en-id" to
                pin(
                    "b3b41f654c2fb3286d007dee1da7b0f47fd27d82",
                    795925L to "e88300911c2c573ec5526777a1e84bae698d20925b82dcef9c7248bb0e537ed0",
                    1366984L to "cda834905a5d478c54a73abc98cc9155dc58217baa130cdf165411265b760d6b",
                    47674781L to "9bfc9cf0f400f86ec11da24b2f56380fcfabab17fb2dbcf7bb4c1754b7076e24",
                    54947023L to "0a59ebfe85137a21055d9f73d9f83a59487f0cff31db452c7db3b6cdeca8e7c2",
                ),
            "Xenova/opus-mt-en-it" to
                pin(
                    "075406e3c8c2c30634d4a1bd8f00c21d9e162011",
                    789468L to "2efff2c37e51842c2817a6770280979b5dd803cebbe2928e576d42a888f89537",
                    2511647L to "40c98ffc0013f2f09ed9127418131738ad9c2de4d8f7f52d52532332bb2bf78c",
                    60597150L to "b51c5110c7ba356ef01ee400d427afe162e657de1d7a2e9a40deedd811b49e6f",
                    67970348L to "f9db146ed7665ea7d437dc4df564e3af5df923366de4d52aaf2c4b4e3e4ae4f1",
                ),
            "Xenova/opus-mt-en-nl" to
                pin(
                    "c3a0541231a7329b4492809fc2bd7ab7d2ceb0bc",
                    789525L to "d05781fde84b8793191528a7a176e1b17f96265388f602379ee6ae3139f59141",
                    1794274L to "b1fba91c620564d90848c5f77b03f13d17949790f8e7c7741e4a8ea13b8b0d91",
                    53937565L to "0febb990f8ca8ed9fd3e0017dfcb55ec5293999f20ead81d2bb4370e9e3120ff",
                    61258735L to "5f8034fddc4cdcb6fa6c3b64a06e1cd9b1955c0c6dcd13e0e47610ab99ac4a99",
                ),
            "Xenova/opus-mt-en-ro" to
                pin(
                    "3d816891778276930df2a45cbfb70689b3fe8981",
                    788572L to "8808225d3a22c80125e8b2935f84d399cc0bffa502bb2aa25e7f279f4af15829",
                    1511210L to "f24171dbbd2c2564271dbe811971ee3482bc6431a74817811dbb4783bb67e331",
                    50105246L to "843d42689aeba847c71e88863d9d6fbba43cac21d115f375e90afc9922ceadc6",
                    57396476L to "fc8721ac95b9b8fb156a76c5515a98e79162ac4749de4862669b0d654d682966",
                ),
            "Xenova/opus-mt-en-ru" to
                pin(
                    "e050376e960175e8ddc5cff85025dc8436cddd68",
                    802781L to "16bebef1389a0b8ab452772c4e35b9e605e5713f8ac7baa71ca701394eaa086d",
                    2726796L to "5cf0d95d930d8d3e783c9e2f46a72f08b43a18060dab4ddefbcb66a733efedcb",
                    51628446L to "97f28d8295d231b7da721ded06fa8c034787df2122cd8f85b904abdc4d15bd53",
                    58931576L to "7efefcd793a5663bc204224a92a123524f3dfe2ffad59e5f73d6734d1b11ad04",
                ),
            "Xenova/opus-mt-en-sv" to
                pin(
                    "33d522d806c041cdebecd549c558d22a2b9b4ea4",
                    790085L to "70d69a2c08a7a2c18e4529c8ff62886aad2f8fd0e94fedeafe4bafc47a5f0d69",
                    1404356L to "460d831ec477916c208f144b0d2368385d78626b946dca077a3e86ae33f0f644",
                    48513438L to "2477c172f2001ee486f2d21e452c4d74838af973dfb58d00cf53632c2e3f3dba",
                    55792232L to "9aa80d76a5c67a89e208367cb0b3315dffbedcc685ce86da0ef9b99442695ee3",
                ),
            "Xenova/opus-mt-en-uk" to
                pin(
                    "e6ca587292984b343fd829b6430ed55858496525",
                    808645L to "4dc9157e60a15b157c2f3d5f892379b03aed111c9fe8ac7cecba5f2aa56379ef",
                    2490886L to "e8b45188b1db6a4e0f960813e1bd493948ab0bc4d57b069ea03e77a78b7567d4",
                    51151774L to "234c3738c258b3b7c913452a4ab6203b1a24f459355af8ef563dd4d94792d087",
                    58451180L to "0892312ea1d359fb749b16deb5005246eb17974bd2b5424344b0e9ae83e0a142",
                ),
            "Xenova/opus-mt-en-vi" to
                pin(
                    "30bcd461c0d7338ad106b36314d3eedc2d4e998c",
                    808612L to "fdd9ab486ca8ea060967105e30db7d8928729c78a67448711d2dd7c3153b37cd",
                    1299764L to "bcc8bbafeb0b6b58fecf244f8da996da9aa45dbea7871164f9c8ce480507f9fe",
                    47105950L to "dfcd7a32be3fdd21cbcf5d354520d626f1768fd6e205ca62a6a11a4641d31f36",
                    54373748L to "1cfc6a84f9c189e6928c9710b281fae3f1f42d4ffbba109e7b4ec8e31ceb06dd",
                ),
            "Xenova/opus-mt-en-xh" to
                pin(
                    "1ab9c4f4400ea4805f220ff5d551d3d0169b7a96",
                    818779L to "dbb63ce8ce4f7ea863915fb95ea115a512346a67e48b3060a3b218408f50413e",
                    1482102L to "427d6edb422e0148dc7acb27fa2cc46f77ab2838583b06b823c9bbf05dc35714",
                    50997150L to "7d990146186a54adc6e8ff0e362b30ec248ace4caedda489aec98d93fad6d1b0",
                    58295348L to "3982753cbe9533b914be3424d6aa1b08b838e58ecd20f025664d9563d49a16a2",
                ),
            "Xenova/opus-mt-en-zh" to
                pin(
                    "046f55aec303cdee3e0318604406d4df20f1e8ea",
                    806435L to "5775ddc9e3ff2fae91554da56468ad35ff56edaba870fea74447bc7234bfdaa8",
                    1747795L to "22c957348eed495ee925afc40a36da3e387c8a34a734c8486967c2dca271613e",
                    52899742L to "d3b7912bf6a9bd27e4c074c2df91d4ff3d5b4bc5f7f6c8d7cc9c805c98fbafee",
                    60212804L to "023be4f841f4c47cd65fffcbaa81c0d99d7f7e0138f7ba0e03fa220a4e688aff",
                ),
            "Xenova/opus-mt-es-de" to
                pin(
                    "7f493e4b81b684478396f37de4c1ebc28ecd5855",
                    818345L to "d15fb47311fe1d385213350041a25dcb2f2b0ceb7d7102b7853b1405b33fd794",
                    1588376L to "d5789816a8a925181ad70fd1c452cd48d6658040e74208512ce18eee55e8e1f9",
                    51005342L to "bb5765b2b22eb48c2865c65098558cfd7e45a45f2f20aafb1cdc85a1f65c4de3",
                    58303604L to "cb6d365ceaefd8141ec6cc3dfa4e2c332d03ffc891ea732efb714e230a94cc2b",
                ),
            "Xenova/opus-mt-es-en" to
                pin(
                    "eadfd7c658a9d8929ac3b8e996b68a68e2c7d480",
                    825924L to "e236ee6d866b635c0142114f8647f39831f9d92534aa2aad75c942f6a78ad0e3",
                    1720044L to "b074b4cca0036ade5a39ea97faabd534e1015482c480fc2cb02c6481983eb163",
                    52899742L to "c01e70f8455efc350831aa2af7ed187b16829241f0018ba07d1ba643a391bc18",
                    60212804L to "4cd91ab30240d295ce907b5100826031838c672005e57e524d711122d75605fa",
                ),
            "Xenova/opus-mt-es-fr" to
                pin(
                    "3bef5f612825d503f6fb85e0527a1fe30f2578c2",
                    818689L to "0807c7b3dabe387a083700920a4b406c7656db09922bf934c25c2fab24706c4d",
                    2487351L to "00298f6b835a284fc55779eb3af674807e71984169682d5156ed92184b3b0f0a",
                    57928094L to "f2c497ebe1c3eadb329b8f36b250e7f87f9a327f46615dc5637492702cd0d2af",
                    65280440L to "f6e43796a68566c95ab387277c223726ac988b307e875c239b340424eb057a92",
                ),
            "Xenova/opus-mt-es-it" to
                pin(
                    "596c67cda7cb919f0d67221f3a31bd7df79f19d0",
                    818750L to "65513650404974598f0fb0a3156a243c12ad57c38fcc3367c2c6aef7ed4d3865",
                    1534392L to "38a184f18ecef75da7e18105aeaeb0e3286cbfc66ab4c03a5238938c3fd1ee86",
                    49843102L to "9e4ba8017de817880e4ad24712015e5935147479d01c25af757af24d61e3fab0",
                    57132284L to "11ac94f23d5c31305d1ff16a8018292eec9b61d5514dd365de856bc6a744ef3f",
                ),
            "Xenova/opus-mt-es-ru" to
                pin(
                    "268ccd60bde3cabde17068d482ca6930512f1a85",
                    829382L to "b309d8a58c506172b66c39fdd552a89792f3fb256f09e0e9a3dbfc0faefa636f",
                    2746317L to "d81cea81bca9898107f3eb07dfaed23252d4f922dec7552af7039a821a756db1",
                    52095390L to "04702c95f2380c074b9458735fffe44b095ef1a7632f0e13a7f7c7440d995241",
                    59402168L to "70fed4fafbc55053da784680b37745224210da4678fbaf69d92c1f6dec3f4e00",
                ),
            "Xenova/opus-mt-et-en" to
                pin(
                    "58104952b730220eb7a9cdbbe19533a064f40dc0",
                    825401L to "b05417b4c18e87989d8663eda31cf4bd869da34229fb8d44c57d9e51000799be",
                    1464263L to "51026e734d953ed6350959c286a4bf47c51cb0b34df03f6002e286307031bb66",
                    49758622L to "65e79eb93f8aea81fe5c66b2cfc574c64c8c5e38a45e08d4b3f7e8354d7e0988",
                    57047144L to "068f7a7db4dbef17a7d20b636fc1b5fdcaa0b5e234763ffdfc059af796bb27e6",
                ),
            "Xenova/opus-mt-fi-de" to
                pin(
                    "6d93339597e19574f543259315d2400939067c1e",
                    846263L to "61fd923d01de44a031300ac59ac6764e4de0c4aa654e7a5da68b5eb8eac0bf6f",
                    1546630L to "d8bc02fc57f230ceaa2293d9331a0bf0bc3ba8804407e2f62d19fb82efcea39d",
                    50068382L to "14aeff0fe87fa21b9eb39f9026f9bc69f191f3f8fdb903ab4328750c9e7b06ca",
                    57359324L to "814051ef45250d1bcc1a961e4aa4f9d87bf825956180bfcaff7bbee36134c40a",
                ),
            "Xenova/opus-mt-fi-en" to
                pin(
                    "a623e4812687be788e3ab720c8a950ab64704793",
                    831865L to "82fcb74f79c5f5b5bf0fe73f7dfb6a646efa50ffb4b2a0cd564a1193c78a032e",
                    1497241L to "df0ff4337b256c5a4709f0c427430d3fc9977fe8cf03b89ad4a45e02faefd6d2",
                    50164638L to "3891d400cfe8693a6f590078302dabc15cbc7289e194a9261d90eceee573dc82",
                    57456332L to "320fb97fed0f0989a3a1a4777f77a8b236f41c2b59c4503f659f5eea5b5f01c6",
                ),
            "Xenova/opus-mt-fr-de" to
                pin(
                    "7eea1996b4480d073cf560fcba6d4480aaf9a2bb",
                    812399L to "e9a9acb44b4f88235ca6cc9f0b4546f942ba34fb1b27937b11386cc8db63ee83",
                    1586444L to "d17e2f6f5ab525264096f440f74a0a4656af422b8617e58bd2202ea0c283e3f9",
                    50929566L to "76e81a715482c10d25fe3cbfe1129b236adcdc75bac4d9cee37bc97dc61ee8dd",
                    58227236L to "d3f4dbe5fbdeae2668a189edfc17edd87876f6df7ff5282803d535c5980bd4a4",
                ),
            "Xenova/opus-mt-fr-en" to
                pin(
                    "6b166a182780e118c997879d0ad5be4b53671644",
                    802397L to "78d0e717c77053f1c4b856d8661d9cb87c64f083a35418c087b9146300e4f585",
                    1458196L to "f2ba9c69ae20f96b8bd821239a9152be422394f980350b77907cffc183db5f2d",
                    50090398L to "e727cb26ac6bf816394c49671af69c9ae5798868fed1e40849872415dffc1772",
                    57381512L to "73bc7ac8e29c42e6f212ebcc29a2991d3646a04aabb642c0036aa54b40e4e1a9",
                ),
            "Xenova/opus-mt-fr-es" to
                pin(
                    "962338be51033b548c13dbb6f4da3ddb8c8aba0e",
                    811963L to "74ffc930c4af87e3bdec6dde479eb36f05152e1a657ec65dfb923baf4b5d27a9",
                    2487351L to "00298f6b835a284fc55779eb3af674807e71984169682d5156ed92184b3b0f0a",
                    57928094L to "946954149b0179a0fb60145a3ed85da2f58868ef2e6a442a1cb4301563b70ac3",
                    65280440L to "ff991f24d534a62db615697ed9555db80be28fbf9e5677d8ebb1f78c6aabc2c6",
                ),
            "Xenova/opus-mt-fr-ro" to
                pin(
                    "d2b0db550987291ebb35cdeb3a5394d176ecdcc6",
                    805835L to "da7b440dd631f5c122a4e79103b3110b8236579647e8626259fa61c44fa5ba03",
                    1456264L to "28e7450ef808485d995ab56971600c62181b6818f81d1c8f6c682fb146726ef6",
                    48615837L to "5ab5cc90fe68460438ffbf31e51ca9de6e1e407357b39c57c99de5b729e9d5f0",
                    55895431L to "11c03ac7e3f08ebd3730a0286778ca36f3b15c0cf775ed5d248c8cc492899f06",
                ),
            "Xenova/opus-mt-fr-ru" to
                pin(
                    "c2ec732b045ae9f0e1ae1ea9267840145a8c03fe",
                    820963L to "e852342099cfac79243a4ee0184eeb426814a84bb44b0cdf50516795d696e373",
                    2787675L to "1b9868de182074d2fc6d606d935b1c80bb18539a2dfc62670ef977571e44651c",
                    52580253L to "058326a2132a61b250d117ca78b4b3b6f53e81479c3d3b6bebf3c58850618743",
                    59890819L to "6f2c1c7baf1c3d7ceed89708bfeabecb4c9987047b6046b85aa71c55580f4512",
                ),
            "Xenova/opus-mt-hi-en" to
                pin(
                    "99853100ed9d932987a6816e8cf7b1b6742a6116",
                    1057690L to "dd20c408ec4568361d32b41080e3f6fa5b82895135bd25c2747b2c145e42d07b",
                    2179709L to "83bf3ef5541c374f1796405a135ffa24d50665f1fcfdb5825f603c70166b4740",
                    50916254L to "dc5a1b084a83019bbb9798809dea5f2d16cc30a9a257238ec93120b3c2892ebf",
                    58213820L to "52655659006c8ce742cc761282d49b3be4e73bfbf080f1b6a546aa96170d5813",
                ),
            "Xenova/opus-mt-hu-en" to
                pin(
                    "c9e8a7617fb4cb4fca3785c5bb22cfe457cde00b",
                    849914L to "e53f2bee88be1541f17929195532b2c77e5bbd6dfb69aeb0589d8fe457a2b6b0",
                    1690844L to "a298c9bcefb63d18f091ef18d674a6b78a424b910aa6c0df1698dfbb3fb79252",
                    51630494L to "f0dce998a12ce35d4880d5f6ac153807be88bb50691244e512e9605b2cabd6fe",
                    58933640L to "c8d9338328feecf6b21ca74a075a8fa6484c45b2fece2b96d2cf65c4cc7c31dd",
                ),
            "Xenova/opus-mt-id-en" to
                pin(
                    "c38ef36c843b71177da903442835c3c870975fd6",
                    800687L to "2a8fefe71c7f26cb0c6aa1b9f0cc0f8d18006b20fe41c547af7f25b9c8333465",
                    1366984L to "cda834905a5d478c54a73abc98cc9155dc58217baa130cdf165411265b760d6b",
                    47674782L to "c5ab889ecf81e120e53f0f39800c0609d8d77b6c4a32212d73a85e3cfeb66293",
                    54947024L to "d65eeab370c2873bdf22a7b2b311f0f636aa693b8edd55c60b6b1db8473268dd",
                ),
            "Xenova/opus-mt-it-en" to
                pin(
                    "fd0b89b9c052adc1f2f64152f555aa17353728be",
                    813709L to "1bd307e2756991d470e4b40172147f7889b46a323b1a9a2150e66274825b1f21",
                    2530593L to "08e5b03ab20b2b9b85d41aed1b36dce2650afcb6e96274a06b7869b2e06884d5",
                    60773278L to "a025d2d85c90da23880116b67175e43e71921d8d2bf446b9f1eacdc86015aa4c",
                    68147852L to "aebc2789cd2ef8062fbda020bac90b61e68458ba98a4c43cea63c1d2310ba2b8",
                ),
            "Xenova/opus-mt-it-es" to
                pin(
                    "0eba27fe6da2208231ea5e7047b0f62241ffc2bb",
                    813114L to "03264679b2a1831b20d3ef2cc946ac99e3acab74ad965d77c637e8253ea30cd3",
                    1534392L to "38a184f18ecef75da7e18105aeaeb0e3286cbfc66ab4c03a5238938c3fd1ee86",
                    49843102L to "3e0ef961235dc192d99555fe015ac0c28c0a93d006e98e6050a13dc45f45bb88",
                    57132284L to "147aa9f62b543cb7a7a119aabc89ce26b7defab212fb2486b2bff94e09986dce",
                ),
            "Xenova/opus-mt-it-fr" to
                pin(
                    "7843e3b7137d19face19cb32e27256888d26fe84",
                    813967L to "7bdce190b91dcd93a386b7f584dbed229fa78a89d16ed0742ad1f348d9082005",
                    1535967L to "0929e03c27b4b39c41e97ed11c677aa076433d5d46684df53324a1d20198178f",
                    50006942L to "02efa49882a03300453fa6816ebc965baff791b280b2d03ac93316739768dd19",
                    57297404L to "062ee6c4f6c2318114239a681849667492667e21b5617458e73a27b1d2db23b7",
                ),
            "Xenova/opus-mt-ja-en" to
                pin(
                    "1a906cfaaf7c8f4193f67f5885c082aa6dbd9d16",
                    781853L to "d0b5c3b10b5959f056ff2c86e2f2356129242ff1fc72d3a4a34d6a8c0eee4e57",
                    1622775L to "a1667b43d021e09c76f385101bd473f20b5691a12cdca7dda43e4a8daff20021",
                    50705822L to "345262b16bcdda1468b0f3380c112b7ce79f731176b4b1d21f6edd5b2ae0d25c",
                    58001744L to "b304d0014e4e1575437b6af95467b6cb54405d923732d8359113bd6dbbee93c0",
                ),
            "Xenova/opus-mt-ko-en" to
                pin(
                    "d9fa1ac6008242100fecb4fff9b0a5917a1be81f",
                    841805L to "c9496f7c2be9aecb84c751ae9f35a875915dde8e3892f652a5c76811ab2a0f49",
                    1849870L to "97197044d4803c664a37f8ca2ced9c3405b8a3df6b262a12da22d990b0d756cd",
                    52899741L to "210e1d2cb5b457cdeeffe288099cc9d1df9f13c35dc3d39fde4ba252af877380",
                    60212803L to "e131732653a6d3cec42a8b65f8844980042b036bdaca931446bc4b3530bc3506",
                ),
            "Xenova/opus-mt-nl-en" to
                pin(
                    "82c42d95d1508037cbe7172d85fd4e940a2f3584",
                    813866L to "f538d23d4b30641cd97c608d2a83890d503aa1286a5560f19ef949404a786e94",
                    1794274L to "b1fba91c620564d90848c5f77b03f13d17949790f8e7c7741e4a8ea13b8b0d91",
                    53937566L to "7b8b1e9071bed8e2394e3bd2f65b952700b1dd1293d087141134c8bac018653b",
                    61258736L to "ad4df9a08f16952c0d9ee06807f54d62fcd07a9109c2c0b8ea05a4422d7bf4d7",
                ),
            "Xenova/opus-mt-nl-fr" to
                pin(
                    "6c8ebb68522ffd80cf3474b2dc44f4b5f741e9cd",
                    814095L to "a2452ac5c28605107318ee5369f7a46b63692f2dcb584397a89fbb876a5e321d",
                    1462960L to "fcdfbeacc62d75c9d235b0882e74409561bee894fdb0336e83a0a1d357c9fa25",
                    49131934L to "357de84fa0df0fe4b8e95adb9d0061118a2a9a4602863390e5e7c2ff505b1b7c",
                    56415560L to "7915cb6d03674552b6f7a3bcd4fe04e4dedd2a16fc120b4bcab39a03c6e6ecb4",
                ),
            "Xenova/opus-mt-no-de" to
                pin(
                    "5ed60d1d245fe19d3ee80a172de6b38724642eb3",
                    301506L to "94a582b51cfa30b11576f1bf58e1d21246f08a16ff1cde6724dd38a4ee7f5de5",
                    155417L to "6374a5591b6ebc3045c9e3deb8395649df05be1dcd4dcaf50fa6448738f5e547",
                    23212445L to "cb86c8276d41db38bb7691e82f457d87c4529f4b1b2d8154a795ac18c4cc26ec",
                    30293569L to "205ac42a2049111dc2201059a4a810f976e95c4c5582b41aa84e1cfcee287476",
                ),
            "Xenova/opus-mt-pl-en" to
                pin(
                    "aeaf0e003b045248c28a559a5ce6027b54ebdaba",
                    834921L to "86b3b5f9de4f5ed9c46321bab1f865e3aa9ddf63094e89b49dd515aeafa79ce4",
                    1642111L to "bd1a4fc17902ffffd8266b1b734c67ce64ce2d9e37a9da8c1f160d1edef69794",
                    52095390L to "2416eb3c6db52a2d116539bf673b596e6a3d1453153b17778e85c9f55249c832",
                    59402168L to "9ad9da5bce473ca06a9b0a3dbf0793675827e5668ab501e5dc65dac8cecd93ba",
                ),
            "Xenova/opus-mt-ro-fr" to
                pin(
                    "48d206ed25c6f5b869a49a79207906c401334727",
                    812298L to "b6fc5554b16a8a7e9cd19fe4e3bd89d003b04f02f4e551c81a52441b84b9973d",
                    1456264L to "28e7450ef808485d995ab56971600c62181b6818f81d1c8f6c682fb146726ef6",
                    48615838L to "8ced79848228be4a14843651ea4d0a98d18aac78d47e2da6f50cf1f99f3044a3",
                    55895432L to "b4ebedce6a24efdd57248c5444be3f6c67d86814249f7e377fadbd7a1221ed0c",
                ),
            "Xenova/opus-mt-ru-en" to
                pin(
                    "afe8c6c738ec81b6d033fd8f44f9678a639a7c67",
                    1080169L to "745998e51ba5b058e38b7ac7765c25c43ed5c1c39cc92b27163b9b2e323c9d7c",
                    2726796L to "5cf0d95d930d8d3e783c9e2f46a72f08b43a18060dab4ddefbcb66a733efedcb",
                    51628446L to "c10df0466540534bb70c4402d539c349b8bfa9968184cad89f51408cf13e7eb7",
                    58931576L to "25e7ff97b201bce64ab9c39749761d657b70b8602bcbc1ce01c67f713e90ffdf",
                ),
            "Xenova/opus-mt-ru-es" to
                pin(
                    "9cb5fb9fae4d5c0c731dcc3ba74c4e0a87f15eb0",
                    1060731L to "581d0ce357f10ff41e4ab32b5771068257470676ec0d555ba73f36e7e7a1c99c",
                    2746317L to "d81cea81bca9898107f3eb07dfaed23252d4f922dec7552af7039a821a756db1",
                    52095390L to "0e48e0ea0f45b967a2994b992027915e1a3983086c40bd11c01c762c0bd36718",
                    59402168L to "c16a3a885622460e9654ba5c22e09768c0165c1a564935ed0de20520df36ac1d",
                ),
            "Xenova/opus-mt-ru-fr" to
                pin(
                    "c7275f468246036d24bfe14ce8465e94e1037af9",
                    1063848L to "50a16a6e7a21936d7a5cd1764c61364660353e2cebb2ed78e55b97bd74e85771",
                    2787675L to "1b9868de182074d2fc6d606d935b1c80bb18539a2dfc62670ef977571e44651c",
                    52580253L to "2b2801424d0f56825cee08950e945189444d08773131c2e3386a71ce1f87fc72",
                    59890819L to "3d25927b7b8f58d46b69782193a55663f5738af397734c834249840c835d51eb",
                ),
            "Xenova/opus-mt-ru-uk" to
                pin(
                    "6d8a744ed6eafd9003bcc2b052c4575de0485e1e",
                    1049819L to "d989ee1653a22aa05280110ca2abaccb8a77b397a64f14576984f0a9f9a8d2ec",
                    3474975L to "e0350396e721f2863a8182e93cad07ba19166ca1cc5ed7d08acfde89003ffea1",
                    49201054L to "5d1531b6d1bad2a7168f82d2c74acbf9a625e4f2913fe7ff476b61b6c7ec4d9a",
                    56485220L to "7b28ef096a0f4dc8eb989ebe6e3ab0b56095f812e7b86258087a8cc6aa8b100b",
                ),
            "Xenova/opus-mt-sv-en" to
                pin(
                    "63a40256869b6a2b29a84e47aa7f03524fa5f3a2",
                    815294L to "845278915ae2a708063110903d08c1e75ebb36607ef16ec9530955e1e95e62b8",
                    1404356L to "460d831ec477916c208f144b0d2368385d78626b946dca077a3e86ae33f0f644",
                    48513438L to "07ae6446ef6520117da869986e396ee55b05c471124ff851399701253fb306cc",
                    55792232L to "29973afcd575cc61d17133d432fa1a81d8ba1f4b717b247384c2eb11342a472d",
                ),
            "Xenova/opus-mt-th-en" to
                pin(
                    "7f0406b972f742985cfbe3be8f61dead9f1bc0e3",
                    1213743L to "01ecb88d0f92bbb20c21257b92e93e301a10971ecd60971e8e637bc3eacd9124",
                    2528379L to "0c199f23b384bedb69a496cd8d901d5d298d05a676cde5db15219a60cd2f5847",
                    51520414L to "37e31edabcadfca300cf13d4dd20087aa1a920cba7b20c738cba8ff44f320bbf",
                    58822700L to "65b9ea697b1b3fc318ab8376d321dcba21b389c61939d13c21bf8b9044300082",
                ),
            "Xenova/opus-mt-tr-en" to
                pin(
                    "78247f41f354af036d24e6f0f8a3d02c6806f96e",
                    839750L to "4a6356e3ee892f2896dbf0b5cabeb51fdf16e03c70b0702cefc8b847e504241c",
                    1688744L to "74f0a0f39956b77598d9654201cb1a178bd421360a4c5d87805089320de0677b",
                    51562398L to "b9b73903b99de7303f3c465b335a9cb695ba6c9c93ef527064f5fe2cf7a3235f",
                    58865012L to "b32325078cf0370f3741a2b22f2bc11a94e219c6ecc56a27eaee1e0f40e24b04",
                ),
            "Xenova/opus-mt-uk-en" to
                pin(
                    "b2ad6afa424aaeff8913ff350860b7a7b7c0a607",
                    1007605L to "7abd810b2df512e6fe177f8732f6a0b3107614c84cc52aba20d805b4cb0d7b6b",
                    2490886L to "e8b45188b1db6a4e0f960813e1bd493948ab0bc4d57b069ea03e77a78b7567d4",
                    51151774L to "5e8c4c7e88742efa0a8e013f3897f17e29357d54b8c86a13472669546d6ed561",
                    58451180L to "ffa6d28d5fa0ff4ed930969d9ca4bac2d80ff11172198e93dc6332db49ddb36b",
                ),
            "Xenova/opus-mt-uk-ru" to
                pin(
                    "cfb76ccd207734d7847679664fa4538cda5ed597",
                    1031670L to "1d8d0a245c07efca75da76f0c68e9d61bc9667af1ee81d230faf14869653b234",
                    3474975L to "e0350396e721f2863a8182e93cad07ba19166ca1cc5ed7d08acfde89003ffea1",
                    49201054L to "6b599e2f4fbf1ea36cf983f1c0f40fcb2bb0ad8f6e0d1a7591da46b5ca9bf48a",
                    56485220L to "2a99fed7dd89b22fee3752b8f6c7ac5e81d563635cf8198f49ca551f498daf76",
                ),
            "Xenova/opus-mt-vi-en" to
                pin(
                    "541dfd72ec07e8f1563795e0224408ad8d729e80",
                    756168L to "9deb4f9e7bebd3876f4bf238a9eb52f2f95a1fba2210a4a8239167c55c15e67d",
                    1301077L to "f84f995b939f2411294d0723df4aaf7853d0bd07143b530edec0697c7d75aa5d",
                    47133597L to "fa7bd78e8bed6bdc03728f62f1592c4bb52d9e12795496604c1e990e102abdb2",
                    54401611L to "540edbcc08bab0b42c03576a759fd9b4d5fc99996ac3178630733916dc2325cb",
                ),
            "Xenova/opus-mt-xh-en" to
                pin(
                    "f2950c1503ae17ba532ea858914ea13838bc2ab1",
                    813935L to "7583f4e0e494a5ca26c637e63489641a46ff8e18f4b87c61d65ee666c6fca727",
                    1482102L to "427d6edb422e0148dc7acb27fa2cc46f77ab2838583b06b823c9bbf05dc35714",
                    50997150L to "91340a48fd07ef1afbd5c185c63de983abf98b2c2b62f1814429a37f73b00a01",
                    58295348L to "f2d6680c914bf98c26f26a856160e1fdeb8e48a1cc0119507fba63e45a3347da",
                ),
            "Xenova/opus-mt-zh-en" to
                pin(
                    "39d480d52a9ea3065a1f117adfe4dbc55de10e6f",
                    804677L to "e27a3a1b539f4959ec72ea60e453f49156289f95d4e6000b29332efc45616203",
                    1747906L to "08a119a1defd522fa047cb5e3bfe3e89633e96caa38ced0dc9cee7ef1021a011",
                    52899742L to "84d5e171b626bc8b6b220d022ac58696e9528c25deeacca62b5cbf4364547a99",
                    60212804L to "c6b7f04ff1ba0fbd1bf6852599b4c0cad6fe512d57cd887f44ef36cf705424cb",
                ),
        )
}
