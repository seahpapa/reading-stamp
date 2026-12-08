package com.syntaxerror.readingstamp.media

/**
 * 실제 기기에서 엉뚱한 문장이 나왔던 사진(THE KIDS TIMES 「The Spider That Lives Underwater」)의 OCR 결과를 그대로 옮긴
 * 줄 목록. 아이가 주로 읽는 영어 신문 학습지 The Kids Times의 한 쪽이다. 본문 거르기([OcrPostProcessorTest])와
 * 제목 찾기([HeadlineFinderTest])가 함께 쓴다.
 *
 * 사진 구성: 위쪽 기사 본문(정답) + 아래 빨간 박스 Word Tips 단어장 + 맨 아래 요일별 스케줄 표
 * + 왼쪽 세로 사진 캡션. 좌표는 1125×1500 기준 픽셀 근사값이다. 블록 번호는 옮기지 않아 모든 줄이 블록 0이다.
 */
object KidsTimesFixture {

    // ---------------------------------------------------------------- 정답 본문

    val bodyLines = listOf(
        line("Most spiders stay on land, but the diving bell spider", 530, 390, 1015, 422),
        line("makes its home underwater! First, it spins a silk", 528, 425, 1015, 457),
        line("shelter among water plants. Then it swims to the", 528, 460, 1000, 492),
        line("surface, collects air on its body, and carries it back to", 528, 495, 1010, 527),
        line("the shelter. The spider releases the air inside, creating", 528, 530, 1010, 562),
        line("a bubble that works like an underwater breathing", 528, 565, 1010, 597),
        line("space. The bubble also collects oxygen from the surrounding water. This", 210, 600, 1010, 632),
        line("allows the spider to stay underwater for long periods and spend almost its", 210, 635, 1010, 667),
        line("entire life in its air-filled home!", 210, 670, 640, 702)
    )

    // ------------------------------------------------- 앱이 실제로 뽑았던 깨진 단어장 줄

    val wordTipsLines = listOf(
        line("diving bel spider 0l / spin (40129) 2\\C / silk", 480, 760, 1000, 790),
        line("400A/ shelter 4, #7}e 7 surface / collect 9oct / carry", 480, 795, 1000, 825),
        line("94öCH / release LHHLHCH / bubble 7| =(GR) / breathing space 9A", 480, 830, 1000, 860),
        line("3/oxygen / surrounding 4°|7 allow", 480, 865, 900, 895),
        line("~Al öEt / period |2/", 480, 900, 700, 930)
    )

    // ---------------------------------------------------------- 세로 캡션·표·머리글·제목

    val noiseLines = listOf(
        line("By Younjer Schulte Bapl, Own work, CC BY-SA 3.0, commons.wikimedia.org/w/index.php?curid=5568070", 150, 380, 175, 590),
        line("Thursday, November 26, 2026", 150, 60, 420, 85),
        line("Aha!", 560, 55, 620, 80),
        line("Lv.3", 700, 58, 740, 80),
        line("The KIDS TIMES 7", 820, 55, 1010, 85),
        line("The Spider That Lives", 180, 130, 780, 200),
        line("Underwater", 165, 215, 870, 300),
        line("Word Tips", 280, 745, 400, 773),
        line("For The Kids Times", 880, 715, 1010, 743),
        line("11월 23일 ~ 11월 27일", 560, 1035, 820, 1060),
        line("LEVEL", 500, 1065, 560, 1085),
        line("MON", 600, 1065, 640, 1085),
        line("TUE", 700, 1065, 740, 1085),
        line("Global News", 600, 1080, 700, 1105),
        line("Aha!", 700, 1080, 745, 1105),
        line("People", 760, 1080, 820, 1105),
        line("Think Together", 860, 1080, 980, 1130),
        line("Focus", 990, 1080, 1050, 1105),
        line("National News", 600, 1160, 700, 1185),
        line("Photo News", 700, 1160, 780, 1185),
        line("Let's Go", 800, 1160, 860, 1185),
        line("Science", 880, 1160, 940, 1185),
        line("Culture", 980, 1160, 1040, 1185),
        line("Together", 820, 1110, 900, 1135)
    )

    val allLines = bodyLines + wordTipsLines + noiseLines

    private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrLine(text, left, top, right, bottom)
}
