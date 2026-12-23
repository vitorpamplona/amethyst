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
                    59842101L to "955cc7be5a942ddef39e9721b7abd888837f41ba65983a86eb428b1bbf23e05c",
                ),
            "Xenova/opus-mt-af-en" to
                pin(
                    "0eba4e40af86c6ad316a58fc9a7ed1134b05fd90",
                    826387L to "2c0775610306d171b4f98a32f28024d0b24927d42c305fdb72d03c551908280d",
                    1435344L to "775116db1e1b3b684a4e40986e8bdbe77708d43c82a111f5aa8791c86fcafbbf",
                    49031070L to "2c368395d19937152ee8ff9f6f04be1a4101acdd84293ffb7c414958a2ab8ead",
                    55943206L to "9a64dca56f6420614629a43960ed38b1f37816b97ee66e03fda40623acf31086",
                ),
            "Xenova/opus-mt-ar-en" to
                pin(
                    "09c7556866400dcc53562ba8d7035119e7d9a2c1",
                    917407L to "484f7210e5f4466f7e5b99b660717c6ef2a6f90746196daba507795b69dc02a2",
                    2257246L to "87b78c097c331672ca22a522c3ba24c5dc2cdff90495dcb52cf742635439a3a0",
                    51790238L to "d9b0d612acff86cf87634b49bda566d1ef39b312837de549786ea18fecefc708",
                    58723930L to "66f2be0af1ad3d875315f7e8ad2de4f8248fba75dc7173b1a93bf48023041e80",
                ),
            "Xenova/opus-mt-cs-en" to
                pin(
                    "c9f7336d1cf49ba5b7a412cba3b86999fa781716",
                    829548L to "a2e6d98cdd54d80ad404ad493a7755e723c8d619e998840eba682e3e3fe25e33",
                    1721470L to "47ef94974271468a6d5dfddd40db2c5251ff5bfccb8b9fe4eee17ed28ed3e663",
                    51623838L to "df08c5a2382cf5a801862f5bc8064cfa5665442db8e7a560d6e580a3d2222e4c",
                    58556230L to "caeed9603bc3802c1c74c8b4616bebc645fb82c0b21ef1c89465644f384aaa54",
                ),
            "Xenova/opus-mt-da-de" to
                pin(
                    "3784087953108e4ee9957c8f9eff11c0bf0cabda",
                    819575L to "b2eaec1a41aba5bdcf1f3e83b8fc96bb8d495b7a386d39a3a2673ebb65481afb",
                    1447826L to "9989094a7d33efae88ae477b62a0ddd89738fc5001e138245c28b385aa15cc67",
                    48817054L to "0bbf838773593709233f3fd99a63b0cffaf2a6f7e51d9ab38b060796b39fa810",
                    55727518L to "fcabc77cfdb85daddd518daf3e125a4c5f1d0a578d994d08cd423ff4ccfc14b1",
                ),
            "Xenova/opus-mt-da-en" to
                pin(
                    "6496d5e47a016552357be8f06294096609256ac4",
                    819654L to "c97d12d35fe411947392d927f0be14985e2ea0e5cf258164db7f37780563ca15",
                    1499868L to "c329aacdc29f1f83df0a4d32ded5858405cccb3ff45558fb2dd0f07d04ad558b",
                    49791389L to "0c4522c24f540c82a3e5ae58a079a9919448adf23798142a1821f189646715d7",
                    56709465L to "feae6f1b8b5c7219d40338e618537505f1c842f7f122f24aa3dbb49691b8e7af",
                ),
            "Xenova/opus-mt-de-en" to
                pin(
                    "399dfd68706739fffd503f876093e455ae268a06",
                    796845L to "bbd1f495eea99c8e21ae086d9146e0fa7b096c3dfdd9ba07ab8b631889df5c9b",
                    1389436L to "d5acea957b265a78554999144459c5e391e0df525864edc8287bc090290baa44",
                    49366942L to "4cedda8f8c89b72a42b3c6cd1e7a27f2de24457093e3bf80cb3e46829641fcd8",
                    56281702L to "e44c1c4b50e8f51e49d4d5e54a9af1550dc74763d4023644a38af62611e6efc9",
                ),
            "Xenova/opus-mt-de-es" to
                pin(
                    "d339419ee3bda301bdcd00249d4436b74664ee7e",
                    828663L to "4c6cf9cacbfbf82db361e3e07df76172cce7d1ef683d4e7d090349c84246caf0",
                    1588376L to "d5789816a8a925181ad70fd1c452cd48d6658040e74208512ce18eee55e8e1f9",
                    51005342L to "54a64cdcdef126647fe4922b33744f6643982084ee0a58b6d441bec5d17f7deb",
                    57932902L to "fbb646ec2d7c749e4fbd474ab2001e9e32c429611e138419a26e25d3e95e8f8c",
                ),
            "Xenova/opus-mt-de-fr" to
                pin(
                    "e783da03d247c4d16778e938530e9b5d7bd1523d",
                    827737L to "965802053f4a59f81d48283bd1160ed49950124891f8f532d98945de4f5e58eb",
                    1586444L to "d17e2f6f5ab525264096f440f74a0a4656af422b8617e58bd2202ea0c283e3f9",
                    50929565L to "90cba5278e60ad6be15594760e718135640185b041d5706cba7762ece724d489",
                    57856533L to "c2e931b9e2bf5f53f5477da3d53e3ec7481a3f8918c86d01539b1f13f6e41189",
                ),
            "Xenova/opus-mt-en-ROMANCE" to
                pin(
                    "9d2ba69ac80c8e8453c3d9a1e2323a0e7b8ca3cd",
                    779155L to "b1f89e7b05828846baf19109a61029a36838f1c4f3defc218e6aee0ee2787864",
                    1587364L to "d9c3b6b01d3a9c9403befa60fd17e4a50dc4929698e3d6b9c2e7f066a9d1f041",
                    52899742L to "b4ddfd9338ba3d7c6b9c2d1410ed94fb7e06741226918cef6148031101bbd019",
                    59842102L to "ec98bfea479f392987bc0eb5696dbf9b042556144c9da249688b54b462a068bc",
                ),
            "Xenova/opus-mt-en-af" to
                pin(
                    "3d48312617d092d77cb5aef9f9e9636ad639dd8d",
                    819272L to "c32b593efa15f5e22d81934adb3a44fbfa0b6bfc112a2a62ffb1b3c4c164ef33",
                    1435344L to "775116db1e1b3b684a4e40986e8bdbe77708d43c82a111f5aa8791c86fcafbbf",
                    49031070L to "c29f3691405596f3dc2862ddfff435305e0be5ff5c2d027abdf41b0e1384fdd5",
                    55943206L to "82613afb12c2a00c59350c4d9ca4c05b33b31a2e3fd695197615386fd1163efb",
                ),
            "Xenova/opus-mt-en-ar" to
                pin(
                    "034a684356c19021a187cda4d7f823298b913921",
                    801074L to "81ac8f4d4ee271f4109eac67560a31f9c2d555463ba5eb95c32c6deee8ae819d",
                    2243581L to "8b74af9e4c1ec122b8d06362db6c38795e10ca2b0156b2110cf08d4716744b76",
                    51773854L to "53c354d87ced44b39085fe8a46a25f09ea4578d442dbce9663f3977228f8a04e",
                    58707418L to "94e6bdf90866151787d014b7b77be0adb0f036418ee04d235ec01238aa8426b9",
                ),
            "Xenova/opus-mt-en-cs" to
                pin(
                    "ed163ca109a93297e2f055eb3397bd33230141ad",
                    788721L to "8cb772d24cbd559a9e0c5dfd4726e1201b07497af59189f107dd812bff1909e7",
                    1721470L to "47ef94974271468a6d5dfddd40db2c5251ff5bfccb8b9fe4eee17ed28ed3e663",
                    51623838L to "5ca546c92abb310fc14e5dcfc421252a83b1595ca91d117cac9afda7ab7d7c38",
                    58556230L to "d6b2a757e26d10cc8f1a290174ab6655c623eeb11bdf71bdf44429f30a1cc164",
                ),
            "Xenova/opus-mt-en-da" to
                pin(
                    "33862dc071a5cc43e821e60742553c501c587e77",
                    788462L to "08d1d21ea3f6f80f06484db753c1a60238b2acfe4aa0fafd496be869857f697f",
                    1499868L to "c329aacdc29f1f83df0a4d32ded5858405cccb3ff45558fb2dd0f07d04ad558b",
                    49791390L to "0b607addd3d4eb4ab6560cbcdac6f0018bf90b52eee2069412ba9f4a2e00f2f6",
                    56709466L to "1a6f5af760f33efd9038bcb805165bf18945cc5eaa547cc69f80d94e627ff282",
                ),
            "Xenova/opus-mt-en-de" to
                pin(
                    "1ca130c44c4c5441ef16d48aae521a424ab644f7",
                    768489L to "678f2a1177d8389f67b66299762dcc4fc567e89b07e212ba91b0c56daecf47ce",
                    1389436L to "d5acea957b265a78554999144459c5e391e0df525864edc8287bc090290baa44",
                    49366942L to "15834b45fabd2dfb8c6c029b3ca3e7289aeefd90ece798ce42bcf548d1bd3b8d",
                    56281702L to "75ef79aa9bde9e3dce9ca584c29507be5f464973f6c600c89ff419bc8de29ebc",
                ),
            "Xenova/opus-mt-en-es" to
                pin(
                    "4b002a4c7edd54a7ced58877258b87f7efd3f892",
                    801636L to "4dd547c24816a335e7b0b2e63376a8f1b3cbfc671eda5ab808dd44fdadaa8791",
                    1720044L to "b074b4cca0036ade5a39ea97faabd534e1015482c480fc2cb02c6481983eb163",
                    52899742L to "03434edd1147e6c49e22066e9dc5888235e99cc35a6711d1c4ea5b06455d5da9",
                    59842102L to "2b45074cc819f1d901e40510d7bc0781d99327d16c7eca04518c4ee0c3d6ba10",
                ),
            "Xenova/opus-mt-en-fi" to
                pin(
                    "4e5799273dbd7cce94c1e99cc9d3acb9f191b8eb",
                    803110L to "412535c7eb38271082f86d9574881af46057dddaf17be876da8021557104a488",
                    1722260L to "5b96eb2965f1f9e0d52408bf83bfa113b3ae32cefd1f6d4f8529966db5938ad1",
                    52899742L to "874d962be7b3d5dadae3e98a156b2df0344febaa17809f6f0411ce23a59ff4c3",
                    59842102L to "4c8c3a0502f385dce8dd2a6b4546aaa69423c7097b5f0b0c77c3f097ce68ddde",
                ),
            "Xenova/opus-mt-en-fr" to
                pin(
                    "28726206f80896b90035bd99cccd5cc1e151f916",
                    778395L to "173e9f493a668fe396d599e28d414a201193094e6ffd7a4678e5aab0f6d3d838",
                    1458196L to "f2ba9c69ae20f96b8bd821239a9152be422394f980350b77907cffc183db5f2d",
                    50090398L to "0a81bdba62f53223740a8c6c6f58e716eba8ea1f92dfa569caf27ed5e3b6a0f7",
                    57010810L to "bdacc5f38e4d2b805a2fc9f38cf43844cdea56666e735137dbacf2a54a785257",
                ),
            "Xenova/opus-mt-en-hi" to
                pin(
                    "7aad72006a1588a9c3485ed6203aed99eebbc872",
                    812240L to "fd4e951487aed00bae6a6c2ee4ef5d8d1db05fd098b19b608046c9334b58d24d",
                    2221738L to "be02f5dfb85054d4f25089f6b347b69d32e98ed4c3d181ed0c789904eb1e3d3b",
                    51337630L to "3045cd6eaf06db96cff853204d6f0ffeb0c5af238a4f5a87a19fcaa94f7493c4",
                    58267786L to "f563f658721046b17aa3f3ec33d12efdb1497c962876ff7d7a5ca513f6b49f4e",
                ),
            "Xenova/opus-mt-en-hu" to
                pin(
                    "1b7df958c1bd8f094eff1ce76d536468923ed7e3",
                    792289L to "13cc9fb7021c19589da645e49efe801ac51e9563db22da262156903ddb98cea6",
                    1690844L to "a298c9bcefb63d18f091ef18d674a6b78a424b910aa6c0df1698dfbb3fb79252",
                    51630494L to "f78d4af0a91fc534b0d0267e85fc7164d326a7b8fb18f46472e2f70d443230af",
                    58562938L to "e3ca003d6491c71a1b4d3682d642723e23debb5611e4ab194156e9fd05e8a7c0",
                ),
            "Xenova/opus-mt-en-id" to
                pin(
                    "b3b41f654c2fb3286d007dee1da7b0f47fd27d82",
                    795925L to "e88300911c2c573ec5526777a1e84bae698d20925b82dcef9c7248bb0e537ed0",
                    1366984L to "cda834905a5d478c54a73abc98cc9155dc58217baa130cdf165411265b760d6b",
                    47674781L to "9bfc9cf0f400f86ec11da24b2f56380fcfabab17fb2dbcf7bb4c1754b7076e24",
                    54576321L to "d46dea5d13bec5ed7552baa5c0917e0d3dfa32e14fb7f09eae534c50d0cfb42f",
                ),
            "Xenova/opus-mt-en-it" to
                pin(
                    "075406e3c8c2c30634d4a1bd8f00c21d9e162011",
                    789468L to "2efff2c37e51842c2817a6770280979b5dd803cebbe2928e576d42a888f89537",
                    2511647L to "40c98ffc0013f2f09ed9127418131738ad9c2de4d8f7f52d52532332bb2bf78c",
                    60597150L to "b51c5110c7ba356ef01ee400d427afe162e657de1d7a2e9a40deedd811b49e6f",
                    67599646L to "d5c77fd7f60eebdf81d3f6f6fecd8e6804529cbcbecc2bb742fd60f225e2cf3e",
                ),
            "Xenova/opus-mt-en-nl" to
                pin(
                    "c3a0541231a7329b4492809fc2bd7ab7d2ceb0bc",
                    789525L to "d05781fde84b8793191528a7a176e1b17f96265388f602379ee6ae3139f59141",
                    1794274L to "b1fba91c620564d90848c5f77b03f13d17949790f8e7c7741e4a8ea13b8b0d91",
                    53937565L to "0febb990f8ca8ed9fd3e0017dfcb55ec5293999f20ead81d2bb4370e9e3120ff",
                    60888033L to "e9d1474106c1bdf8aaf236eb7ace8a29edf6fee655c583132f521e5b63ccbf97",
                ),
            "Xenova/opus-mt-en-ro" to
                pin(
                    "3d816891778276930df2a45cbfb70689b3fe8981",
                    788572L to "8808225d3a22c80125e8b2935f84d399cc0bffa502bb2aa25e7f279f4af15829",
                    1511210L to "f24171dbbd2c2564271dbe811971ee3482bc6431a74817811dbb4783bb67e331",
                    50105246L to "843d42689aeba847c71e88863d9d6fbba43cac21d115f375e90afc9922ceadc6",
                    57025774L to "750ae52709f955bc95aec9cf7a4ea3d9e5525fc164e58b36a3a6424bfafd921f",
                ),
            "Xenova/opus-mt-en-ru" to
                pin(
                    "e050376e960175e8ddc5cff85025dc8436cddd68",
                    802781L to "16bebef1389a0b8ab452772c4e35b9e605e5713f8ac7baa71ca701394eaa086d",
                    2726796L to "5cf0d95d930d8d3e783c9e2f46a72f08b43a18060dab4ddefbcb66a733efedcb",
                    51628446L to "97f28d8295d231b7da721ded06fa8c034787df2122cd8f85b904abdc4d15bd53",
                    58560874L to "7e4e602c31130176b086cd4bf31d6d08d44a6a367617e910870e0ea3e5408574",
                ),
            "Xenova/opus-mt-en-sv" to
                pin(
                    "33d522d806c041cdebecd549c558d22a2b9b4ea4",
                    790085L to "70d69a2c08a7a2c18e4529c8ff62886aad2f8fd0e94fedeafe4bafc47a5f0d69",
                    1404356L to "460d831ec477916c208f144b0d2368385d78626b946dca077a3e86ae33f0f644",
                    48513438L to "2477c172f2001ee486f2d21e452c4d74838af973dfb58d00cf53632c2e3f3dba",
                    55421530L to "953946225fb335da55b2d0568ae55cc30bacaf598920055c3cacf199e785cb6c",
                ),
            "Xenova/opus-mt-en-uk" to
                pin(
                    "e6ca587292984b343fd829b6430ed55858496525",
                    808645L to "4dc9157e60a15b157c2f3d5f892379b03aed111c9fe8ac7cecba5f2aa56379ef",
                    2490886L to "e8b45188b1db6a4e0f960813e1bd493948ab0bc4d57b069ea03e77a78b7567d4",
                    51151774L to "234c3738c258b3b7c913452a4ab6203b1a24f459355af8ef563dd4d94792d087",
                    58080478L to "60881867e00ee1c5ef5fb79cde3a52e5d76437199731cd6896b1cd948bb3ea29",
                ),
            "Xenova/opus-mt-en-vi" to
                pin(
                    "30bcd461c0d7338ad106b36314d3eedc2d4e998c",
                    808612L to "fdd9ab486ca8ea060967105e30db7d8928729c78a67448711d2dd7c3153b37cd",
                    1299764L to "bcc8bbafeb0b6b58fecf244f8da996da9aa45dbea7871164f9c8ce480507f9fe",
                    47105950L to "dfcd7a32be3fdd21cbcf5d354520d626f1768fd6e205ca62a6a11a4641d31f36",
                    54003046L to "cde3e02aaca72cfaf2267f6c31c4dcc1b323d769bf90c273f2a1c1d56198ddba",
                ),
            "Xenova/opus-mt-en-xh" to
                pin(
                    "1ab9c4f4400ea4805f220ff5d551d3d0169b7a96",
                    818779L to "dbb63ce8ce4f7ea863915fb95ea115a512346a67e48b3060a3b218408f50413e",
                    1482102L to "427d6edb422e0148dc7acb27fa2cc46f77ab2838583b06b823c9bbf05dc35714",
                    50997150L to "7d990146186a54adc6e8ff0e362b30ec248ace4caedda489aec98d93fad6d1b0",
                    57924646L to "eb6c20c7f91b378d961011a429f7eb0b81c173d9313c9bec58c498bb45f6a51a",
                ),
            "Xenova/opus-mt-en-zh" to
                pin(
                    "046f55aec303cdee3e0318604406d4df20f1e8ea",
                    806435L to "5775ddc9e3ff2fae91554da56468ad35ff56edaba870fea74447bc7234bfdaa8",
                    1747795L to "22c957348eed495ee925afc40a36da3e387c8a34a734c8486967c2dca271613e",
                    52899742L to "d3b7912bf6a9bd27e4c074c2df91d4ff3d5b4bc5f7f6c8d7cc9c805c98fbafee",
                    59842102L to "2c66a3981099b40edbb3a0d65e015d05964d42fecb9780f8422776eff5939112",
                ),
            "Xenova/opus-mt-es-de" to
                pin(
                    "7f493e4b81b684478396f37de4c1ebc28ecd5855",
                    818345L to "d15fb47311fe1d385213350041a25dcb2f2b0ceb7d7102b7853b1405b33fd794",
                    1588376L to "d5789816a8a925181ad70fd1c452cd48d6658040e74208512ce18eee55e8e1f9",
                    51005342L to "bb5765b2b22eb48c2865c65098558cfd7e45a45f2f20aafb1cdc85a1f65c4de3",
                    57932902L to "0c03bc4be5894719d6eb8ed94e0b2874bcc7d3ef643cf1758c0441de8814d3d3",
                ),
            "Xenova/opus-mt-es-en" to
                pin(
                    "eadfd7c658a9d8929ac3b8e996b68a68e2c7d480",
                    825924L to "e236ee6d866b635c0142114f8647f39831f9d92534aa2aad75c942f6a78ad0e3",
                    1720044L to "b074b4cca0036ade5a39ea97faabd534e1015482c480fc2cb02c6481983eb163",
                    52899742L to "c01e70f8455efc350831aa2af7ed187b16829241f0018ba07d1ba643a391bc18",
                    59842102L to "d518f1f0041b2831f0aeb5a087cf899742cd9d4b574f6b98ad9f816b8c06925b",
                ),
            "Xenova/opus-mt-es-fr" to
                pin(
                    "3bef5f612825d503f6fb85e0527a1fe30f2578c2",
                    818689L to "0807c7b3dabe387a083700920a4b406c7656db09922bf934c25c2fab24706c4d",
                    2487351L to "00298f6b835a284fc55779eb3af674807e71984169682d5156ed92184b3b0f0a",
                    57928094L to "f2c497ebe1c3eadb329b8f36b250e7f87f9a327f46615dc5637492702cd0d2af",
                    64909738L to "6181188095a4a158ca3d7046127d7b8965984680e52ea9c0d50eb919221a43b5",
                ),
            "Xenova/opus-mt-es-it" to
                pin(
                    "596c67cda7cb919f0d67221f3a31bd7df79f19d0",
                    818750L to "65513650404974598f0fb0a3156a243c12ad57c38fcc3367c2c6aef7ed4d3865",
                    1534392L to "38a184f18ecef75da7e18105aeaeb0e3286cbfc66ab4c03a5238938c3fd1ee86",
                    49843102L to "9e4ba8017de817880e4ad24712015e5935147479d01c25af757af24d61e3fab0",
                    56761582L to "0a15be5a59252410b8b4f4b50cbee45f713ff1f60b964aa07e396987bbc9a108",
                ),
            "Xenova/opus-mt-es-ru" to
                pin(
                    "268ccd60bde3cabde17068d482ca6930512f1a85",
                    829382L to "b309d8a58c506172b66c39fdd552a89792f3fb256f09e0e9a3dbfc0faefa636f",
                    2746317L to "d81cea81bca9898107f3eb07dfaed23252d4f922dec7552af7039a821a756db1",
                    52095390L to "04702c95f2380c074b9458735fffe44b095ef1a7632f0e13a7f7c7440d995241",
                    59031466L to "648cc96da4127a7ad9623e0d7f6da5c103a4438c64c697cb4fe9ff76148f7819",
                ),
            "Xenova/opus-mt-et-en" to
                pin(
                    "58104952b730220eb7a9cdbbe19533a064f40dc0",
                    825401L to "b05417b4c18e87989d8663eda31cf4bd869da34229fb8d44c57d9e51000799be",
                    1464263L to "51026e734d953ed6350959c286a4bf47c51cb0b34df03f6002e286307031bb66",
                    49758622L to "65e79eb93f8aea81fe5c66b2cfc574c64c8c5e38a45e08d4b3f7e8354d7e0988",
                    56676442L to "e045acb037f4337955472f7304fbff168ae5324c7dd433985eb37fa20a11228b",
                ),
            "Xenova/opus-mt-fi-de" to
                pin(
                    "6d93339597e19574f543259315d2400939067c1e",
                    846263L to "61fd923d01de44a031300ac59ac6764e4de0c4aa654e7a5da68b5eb8eac0bf6f",
                    1546630L to "d8bc02fc57f230ceaa2293d9331a0bf0bc3ba8804407e2f62d19fb82efcea39d",
                    50068382L to "14aeff0fe87fa21b9eb39f9026f9bc69f191f3f8fdb903ab4328750c9e7b06ca",
                    56988622L to "9e7e4384a059a6db1654a50a54dab939481b77166c79344efa83d41d560f067c",
                ),
            "Xenova/opus-mt-fi-en" to
                pin(
                    "a623e4812687be788e3ab720c8a950ab64704793",
                    831865L to "82fcb74f79c5f5b5bf0fe73f7dfb6a646efa50ffb4b2a0cd564a1193c78a032e",
                    1497241L to "df0ff4337b256c5a4709f0c427430d3fc9977fe8cf03b89ad4a45e02faefd6d2",
                    50164638L to "3891d400cfe8693a6f590078302dabc15cbc7289e194a9261d90eceee573dc82",
                    57085630L to "d1001aff511a27a09f7f4d1406f7996c1b255fe9c5a40cc0deeb220bd675b615",
                ),
            "Xenova/opus-mt-fr-de" to
                pin(
                    "7eea1996b4480d073cf560fcba6d4480aaf9a2bb",
                    812399L to "e9a9acb44b4f88235ca6cc9f0b4546f942ba34fb1b27937b11386cc8db63ee83",
                    1586444L to "d17e2f6f5ab525264096f440f74a0a4656af422b8617e58bd2202ea0c283e3f9",
                    50929566L to "76e81a715482c10d25fe3cbfe1129b236adcdc75bac4d9cee37bc97dc61ee8dd",
                    57856534L to "45c6444d3e25d077fe9c64217c11d2ff861a62e1405ca0f65c5a556c3a2a1eb4",
                ),
            "Xenova/opus-mt-fr-en" to
                pin(
                    "6b166a182780e118c997879d0ad5be4b53671644",
                    802397L to "78d0e717c77053f1c4b856d8661d9cb87c64f083a35418c087b9146300e4f585",
                    1458196L to "f2ba9c69ae20f96b8bd821239a9152be422394f980350b77907cffc183db5f2d",
                    50090398L to "e727cb26ac6bf816394c49671af69c9ae5798868fed1e40849872415dffc1772",
                    57010810L to "8c5a0c5d113a1c4c5ae46e014aacf770f3bff2109fe8b74ead6aae5c5f408ffc",
                ),
            "Xenova/opus-mt-fr-es" to
                pin(
                    "962338be51033b548c13dbb6f4da3ddb8c8aba0e",
                    811963L to "74ffc930c4af87e3bdec6dde479eb36f05152e1a657ec65dfb923baf4b5d27a9",
                    2487351L to "00298f6b835a284fc55779eb3af674807e71984169682d5156ed92184b3b0f0a",
                    57928094L to "946954149b0179a0fb60145a3ed85da2f58868ef2e6a442a1cb4301563b70ac3",
                    64909738L to "733e93de273f0bfc483e37d66125aefae7525f91e6e10bd2d480b7f831301348",
                ),
            "Xenova/opus-mt-fr-ro" to
                pin(
                    "d2b0db550987291ebb35cdeb3a5394d176ecdcc6",
                    805835L to "da7b440dd631f5c122a4e79103b3110b8236579647e8626259fa61c44fa5ba03",
                    1456264L to "28e7450ef808485d995ab56971600c62181b6818f81d1c8f6c682fb146726ef6",
                    48615837L to "5ab5cc90fe68460438ffbf31e51ca9de6e1e407357b39c57c99de5b729e9d5f0",
                    55524729L to "d8fbd939b7a4e10209751f0cc7a87e5a0fea215db107b2a3495e8bd40e88b209",
                ),
            "Xenova/opus-mt-fr-ru" to
                pin(
                    "c2ec732b045ae9f0e1ae1ea9267840145a8c03fe",
                    820963L to "e852342099cfac79243a4ee0184eeb426814a84bb44b0cdf50516795d696e373",
                    2787675L to "1b9868de182074d2fc6d606d935b1c80bb18539a2dfc62670ef977571e44651c",
                    52580253L to "058326a2132a61b250d117ca78b4b3b6f53e81479c3d3b6bebf3c58850618743",
                    59520117L to "97ad9b2f99421bd72cc026fcdd0ed579415408fcca910a7de8f9e3a06b7088a4",
                ),
            "Xenova/opus-mt-hi-en" to
                pin(
                    "99853100ed9d932987a6816e8cf7b1b6742a6116",
                    1057690L to "dd20c408ec4568361d32b41080e3f6fa5b82895135bd25c2747b2c145e42d07b",
                    2179709L to "83bf3ef5541c374f1796405a135ffa24d50665f1fcfdb5825f603c70166b4740",
                    50916254L to "dc5a1b084a83019bbb9798809dea5f2d16cc30a9a257238ec93120b3c2892ebf",
                    57843118L to "d04d5119a4059792ac9ff48500f539535aee85283ad0a7eb3477ab5d7f4eddf3",
                ),
            "Xenova/opus-mt-hu-en" to
                pin(
                    "c9e8a7617fb4cb4fca3785c5bb22cfe457cde00b",
                    849914L to "e53f2bee88be1541f17929195532b2c77e5bbd6dfb69aeb0589d8fe457a2b6b0",
                    1690844L to "a298c9bcefb63d18f091ef18d674a6b78a424b910aa6c0df1698dfbb3fb79252",
                    51630494L to "f0dce998a12ce35d4880d5f6ac153807be88bb50691244e512e9605b2cabd6fe",
                    58562938L to "bec30ea95c7331e4fb33ee61a9812d2a4a234fbcd116a21a86b114aa8b7fb2c5",
                ),
            "Xenova/opus-mt-id-en" to
                pin(
                    "c38ef36c843b71177da903442835c3c870975fd6",
                    800687L to "2a8fefe71c7f26cb0c6aa1b9f0cc0f8d18006b20fe41c547af7f25b9c8333465",
                    1366984L to "cda834905a5d478c54a73abc98cc9155dc58217baa130cdf165411265b760d6b",
                    47674782L to "c5ab889ecf81e120e53f0f39800c0609d8d77b6c4a32212d73a85e3cfeb66293",
                    54576322L to "e72a8b1062477950b6464b1fcfb37a99c196618e5bb67222451472ea52e98090",
                ),
            "Xenova/opus-mt-it-en" to
                pin(
                    "fd0b89b9c052adc1f2f64152f555aa17353728be",
                    813709L to "1bd307e2756991d470e4b40172147f7889b46a323b1a9a2150e66274825b1f21",
                    2530593L to "08e5b03ab20b2b9b85d41aed1b36dce2650afcb6e96274a06b7869b2e06884d5",
                    60773278L to "a025d2d85c90da23880116b67175e43e71921d8d2bf446b9f1eacdc86015aa4c",
                    67777150L to "203bac7b98e438e65e1ddfcbec254ffb6811e6a8f4f71e93517ca9550323bf6e",
                ),
            "Xenova/opus-mt-it-es" to
                pin(
                    "0eba27fe6da2208231ea5e7047b0f62241ffc2bb",
                    813114L to "03264679b2a1831b20d3ef2cc946ac99e3acab74ad965d77c637e8253ea30cd3",
                    1534392L to "38a184f18ecef75da7e18105aeaeb0e3286cbfc66ab4c03a5238938c3fd1ee86",
                    49843102L to "3e0ef961235dc192d99555fe015ac0c28c0a93d006e98e6050a13dc45f45bb88",
                    56761582L to "c77b7e7d45534fa3d21687864ce947d299f8739a52e38d26f2e54b7475b01798",
                ),
            "Xenova/opus-mt-it-fr" to
                pin(
                    "7843e3b7137d19face19cb32e27256888d26fe84",
                    813967L to "7bdce190b91dcd93a386b7f584dbed229fa78a89d16ed0742ad1f348d9082005",
                    1535967L to "0929e03c27b4b39c41e97ed11c677aa076433d5d46684df53324a1d20198178f",
                    50006942L to "02efa49882a03300453fa6816ebc965baff791b280b2d03ac93316739768dd19",
                    56926702L to "50678339d48e2aeb222c1f104a590b9d840fd43e46e155c6eeb333c29eb0643a",
                ),
            "Xenova/opus-mt-ja-en" to
                pin(
                    "1a906cfaaf7c8f4193f67f5885c082aa6dbd9d16",
                    781853L to "d0b5c3b10b5959f056ff2c86e2f2356129242ff1fc72d3a4a34d6a8c0eee4e57",
                    1622775L to "a1667b43d021e09c76f385101bd473f20b5691a12cdca7dda43e4a8daff20021",
                    50705822L to "345262b16bcdda1468b0f3380c112b7ce79f731176b4b1d21f6edd5b2ae0d25c",
                    57631042L to "ec639efdbb8dd9a5c458ab3aeeaee34402b21200eb9c24a95a32a16f0bb22d66",
                ),
            "Xenova/opus-mt-ko-en" to
                pin(
                    "d9fa1ac6008242100fecb4fff9b0a5917a1be81f",
                    841805L to "c9496f7c2be9aecb84c751ae9f35a875915dde8e3892f652a5c76811ab2a0f49",
                    1849870L to "97197044d4803c664a37f8ca2ced9c3405b8a3df6b262a12da22d990b0d756cd",
                    52899741L to "210e1d2cb5b457cdeeffe288099cc9d1df9f13c35dc3d39fde4ba252af877380",
                    59842101L to "0c961ea33a62ea84e73c9ec94c0737e65d06b5f73a7d0398b018fbbb7262d929",
                ),
            "Xenova/opus-mt-nl-en" to
                pin(
                    "82c42d95d1508037cbe7172d85fd4e940a2f3584",
                    813866L to "f538d23d4b30641cd97c608d2a83890d503aa1286a5560f19ef949404a786e94",
                    1794274L to "b1fba91c620564d90848c5f77b03f13d17949790f8e7c7741e4a8ea13b8b0d91",
                    53937566L to "7b8b1e9071bed8e2394e3bd2f65b952700b1dd1293d087141134c8bac018653b",
                    60888034L to "d70da1130c5a0746f8f18081854511b5a0671e563a56b4dd7870b2eb922944cc",
                ),
            "Xenova/opus-mt-nl-fr" to
                pin(
                    "6c8ebb68522ffd80cf3474b2dc44f4b5f741e9cd",
                    814095L to "a2452ac5c28605107318ee5369f7a46b63692f2dcb584397a89fbb876a5e321d",
                    1462960L to "fcdfbeacc62d75c9d235b0882e74409561bee894fdb0336e83a0a1d357c9fa25",
                    49131934L to "357de84fa0df0fe4b8e95adb9d0061118a2a9a4602863390e5e7c2ff505b1b7c",
                    56044858L to "0c5b9b864ee0628850d7f50ed24f8da3b0fddef285ffe23724d21fb0ac564c02",
                ),
            "Xenova/opus-mt-no-de" to
                pin(
                    "5ed60d1d245fe19d3ee80a172de6b38724642eb3",
                    301506L to "94a582b51cfa30b11576f1bf58e1d21246f08a16ff1cde6724dd38a4ee7f5de5",
                    155417L to "6374a5591b6ebc3045c9e3deb8395649df05be1dcd4dcaf50fa6448738f5e547",
                    23212445L to "cb86c8276d41db38bb7691e82f457d87c4529f4b1b2d8154a795ac18c4cc26ec",
                    29922870L to "57332e74b29d75672de88ef08ef7e31c2ff8de9f95542ef321cbb6c86c212a25",
                ),
            "Xenova/opus-mt-pl-en" to
                pin(
                    "aeaf0e003b045248c28a559a5ce6027b54ebdaba",
                    834921L to "86b3b5f9de4f5ed9c46321bab1f865e3aa9ddf63094e89b49dd515aeafa79ce4",
                    1642111L to "bd1a4fc17902ffffd8266b1b734c67ce64ce2d9e37a9da8c1f160d1edef69794",
                    52095390L to "2416eb3c6db52a2d116539bf673b596e6a3d1453153b17778e85c9f55249c832",
                    59031466L to "a459f0f27fcb96752c6b2c7cc14e576fe2049247c5dc310283fb783cce6908ca",
                ),
            "Xenova/opus-mt-ro-fr" to
                pin(
                    "48d206ed25c6f5b869a49a79207906c401334727",
                    812298L to "b6fc5554b16a8a7e9cd19fe4e3bd89d003b04f02f4e551c81a52441b84b9973d",
                    1456264L to "28e7450ef808485d995ab56971600c62181b6818f81d1c8f6c682fb146726ef6",
                    48615838L to "8ced79848228be4a14843651ea4d0a98d18aac78d47e2da6f50cf1f99f3044a3",
                    55524730L to "8b5830217863f278d8775d1757ec02815242302c421eff681b6164c6d632cfba",
                ),
            "Xenova/opus-mt-ru-en" to
                pin(
                    "afe8c6c738ec81b6d033fd8f44f9678a639a7c67",
                    1080169L to "745998e51ba5b058e38b7ac7765c25c43ed5c1c39cc92b27163b9b2e323c9d7c",
                    2726796L to "5cf0d95d930d8d3e783c9e2f46a72f08b43a18060dab4ddefbcb66a733efedcb",
                    51628446L to "c10df0466540534bb70c4402d539c349b8bfa9968184cad89f51408cf13e7eb7",
                    58560874L to "d880abf58612013815554ef55c98d0f28b68190b2cb6f65c39d6e834f51dda8c",
                ),
            "Xenova/opus-mt-ru-es" to
                pin(
                    "9cb5fb9fae4d5c0c731dcc3ba74c4e0a87f15eb0",
                    1060731L to "581d0ce357f10ff41e4ab32b5771068257470676ec0d555ba73f36e7e7a1c99c",
                    2746317L to "d81cea81bca9898107f3eb07dfaed23252d4f922dec7552af7039a821a756db1",
                    52095390L to "0e48e0ea0f45b967a2994b992027915e1a3983086c40bd11c01c762c0bd36718",
                    59031466L to "971ba2023a14b6f8bc877abc7986ec9d61945d2b6e73577153e70c228cba4d14",
                ),
            "Xenova/opus-mt-ru-fr" to
                pin(
                    "c7275f468246036d24bfe14ce8465e94e1037af9",
                    1063848L to "50a16a6e7a21936d7a5cd1764c61364660353e2cebb2ed78e55b97bd74e85771",
                    2787675L to "1b9868de182074d2fc6d606d935b1c80bb18539a2dfc62670ef977571e44651c",
                    52580253L to "2b2801424d0f56825cee08950e945189444d08773131c2e3386a71ce1f87fc72",
                    59520117L to "cfc8f1f437256cb56d639bea3010ef74f547d847dc64575d5bf5addd31026bec",
                ),
            "Xenova/opus-mt-ru-uk" to
                pin(
                    "6d8a744ed6eafd9003bcc2b052c4575de0485e1e",
                    1049819L to "d989ee1653a22aa05280110ca2abaccb8a77b397a64f14576984f0a9f9a8d2ec",
                    3474975L to "e0350396e721f2863a8182e93cad07ba19166ca1cc5ed7d08acfde89003ffea1",
                    49201054L to "5d1531b6d1bad2a7168f82d2c74acbf9a625e4f2913fe7ff476b61b6c7ec4d9a",
                    56114518L to "807d4dea2f973ac13a6cde2208f6465ac9d617676285c8b1aff24b3bce578073",
                ),
            "Xenova/opus-mt-sv-en" to
                pin(
                    "63a40256869b6a2b29a84e47aa7f03524fa5f3a2",
                    815294L to "845278915ae2a708063110903d08c1e75ebb36607ef16ec9530955e1e95e62b8",
                    1404356L to "460d831ec477916c208f144b0d2368385d78626b946dca077a3e86ae33f0f644",
                    48513438L to "07ae6446ef6520117da869986e396ee55b05c471124ff851399701253fb306cc",
                    55421530L to "31965a3c359076de33f9676ec0ec88312b34c64a35d648e99f81bf79ca883ad4",
                ),
            "Xenova/opus-mt-th-en" to
                pin(
                    "7f0406b972f742985cfbe3be8f61dead9f1bc0e3",
                    1213743L to "01ecb88d0f92bbb20c21257b92e93e301a10971ecd60971e8e637bc3eacd9124",
                    2528379L to "0c199f23b384bedb69a496cd8d901d5d298d05a676cde5db15219a60cd2f5847",
                    51520414L to "37e31edabcadfca300cf13d4dd20087aa1a920cba7b20c738cba8ff44f320bbf",
                    58451998L to "15a61bb72df5b3f938469d7ba867909e19bf235bba6195b3811ce12c7bebbcc1",
                ),
            "Xenova/opus-mt-tr-en" to
                pin(
                    "78247f41f354af036d24e6f0f8a3d02c6806f96e",
                    839750L to "4a6356e3ee892f2896dbf0b5cabeb51fdf16e03c70b0702cefc8b847e504241c",
                    1688744L to "74f0a0f39956b77598d9654201cb1a178bd421360a4c5d87805089320de0677b",
                    51562398L to "b9b73903b99de7303f3c465b335a9cb695ba6c9c93ef527064f5fe2cf7a3235f",
                    58494310L to "70a8a968a4fe8cbf75733fb287957e53c204f17513ff7445e5a68e66874f1ec4",
                ),
            "Xenova/opus-mt-uk-en" to
                pin(
                    "b2ad6afa424aaeff8913ff350860b7a7b7c0a607",
                    1007605L to "7abd810b2df512e6fe177f8732f6a0b3107614c84cc52aba20d805b4cb0d7b6b",
                    2490886L to "e8b45188b1db6a4e0f960813e1bd493948ab0bc4d57b069ea03e77a78b7567d4",
                    51151774L to "5e8c4c7e88742efa0a8e013f3897f17e29357d54b8c86a13472669546d6ed561",
                    58080478L to "83b44c8e29a1667c010f9ce6a261c060f03d55f25b57715be7e148a090d8674e",
                ),
            "Xenova/opus-mt-uk-ru" to
                pin(
                    "cfb76ccd207734d7847679664fa4538cda5ed597",
                    1031670L to "1d8d0a245c07efca75da76f0c68e9d61bc9667af1ee81d230faf14869653b234",
                    3474975L to "e0350396e721f2863a8182e93cad07ba19166ca1cc5ed7d08acfde89003ffea1",
                    49201054L to "6b599e2f4fbf1ea36cf983f1c0f40fcb2bb0ad8f6e0d1a7591da46b5ca9bf48a",
                    56114518L to "3a5ce3c104ae82600b98416db17a78a9abba58851435a97ec9e51ee3a17d30a1",
                ),
            "Xenova/opus-mt-vi-en" to
                pin(
                    "541dfd72ec07e8f1563795e0224408ad8d729e80",
                    756168L to "9deb4f9e7bebd3876f4bf238a9eb52f2f95a1fba2210a4a8239167c55c15e67d",
                    1301077L to "f84f995b939f2411294d0723df4aaf7853d0bd07143b530edec0697c7d75aa5d",
                    47133597L to "fa7bd78e8bed6bdc03728f62f1592c4bb52d9e12795496604c1e990e102abdb2",
                    54030909L to "7ba31d206ad237dbd35dbf46b9fe4d0368c082fd9e2d0e9603bd709facf4119d",
                ),
            "Xenova/opus-mt-xh-en" to
                pin(
                    "f2950c1503ae17ba532ea858914ea13838bc2ab1",
                    813935L to "7583f4e0e494a5ca26c637e63489641a46ff8e18f4b87c61d65ee666c6fca727",
                    1482102L to "427d6edb422e0148dc7acb27fa2cc46f77ab2838583b06b823c9bbf05dc35714",
                    50997150L to "91340a48fd07ef1afbd5c185c63de983abf98b2c2b62f1814429a37f73b00a01",
                    57924646L to "fdbab46acf9b6cacc4f30c701dc3532e1909512a73fe3694b23552cdc7b72bae",
                ),
            "Xenova/opus-mt-zh-en" to
                pin(
                    "39d480d52a9ea3065a1f117adfe4dbc55de10e6f",
                    804677L to "e27a3a1b539f4959ec72ea60e453f49156289f95d4e6000b29332efc45616203",
                    1747906L to "08a119a1defd522fa047cb5e3bfe3e89633e96caa38ced0dc9cee7ef1021a011",
                    52899742L to "84d5e171b626bc8b6b220d022ac58696e9528c25deeacca62b5cbf4364547a99",
                    59842102L to "debcc3054b9ff9aaed972bd6e251a459abe1e2f1402da1efa63163dc2f46ef73",
                ),
        )
}
