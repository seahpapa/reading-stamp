package com.syntaxerror.readingstamp.media

/**
 * 작업 15 기기 확인에서 쓴 영어 신문 흉내 시험 그림 두 장을 API 37 에뮬레이터의 ML Kit(한국어 모델 16.0.1)으로 읽은 줄 그대로다.
 * 좌표는 원본 PNG 픽셀, 블록 번호는 ML Kit이 돌려준 그대로다. 두 장 모두 본문이 27px 세리프에 줄 간격 1.55배로 넓어서, 같은 문단 안의
 * 줄 사이 빈칸(16~18px)이 줄 높이(20~26px)의 0.7배 안팎이다.
 *
 * - [penguins] 1240×1754: 신문 이름(큰 글씨), 섹션 띠, 날짜 줄, 제목, 사진 설명, 본문 세 문단(6문장), 출처 줄.
 * - [robot] 1240×1300: 쪽 머리글, 제목, 사진 설명, 본문 두 문단(4문장), 오른쪽 정렬 출처 줄. 둘째 문단의 둘째 줄이 첫 줄보다 18px 아래다.
 */
object EmulatorNewsPagesFixture {

    val penguins = listOf(
        line("The Kids Times", 82, 86, 672, 136, block = 0),
        line("WORLD NEWS", 89, 205, 199, 218, block = 1),
        line("Vol. 12 No. 48 | Monday, December 7,2026", 851, 137, 1159, 154, block = 2),
        line("Penguins Return to the lcy Coast", 84, 253, 983, 308, block = 3),
        line(
            "Emperor penguins walk across the sea ice near the coast of Antarctica. (Photo: Polar Research Center)",
            81, 768, 791, 783, block = 4
        ),
        line(
            "Every winter, thousands of emperor penguins walk across the frozen sea to reach their",
            81, 824, 1160, 849, block = 5
        ),
        line("nesting grounds. Scientists say that more birds arrived this year than last year.", 81, 866, 1022, 891, block = 5),
        line(
            "The penguins huddle together to stay warm when the wind blows hard. Each bird takes a",
            80, 929, 1159, 955, block = 6
        ),
        line(
            "turn standing on the outside of the group, and then it moves back to the warm middle.",
            81, 971, 1118, 995, block = 6
        ),
        line(
            "Researchers hope the sea ice will stay strong until the chicks are ready to swim. They will",
            82, 1035, 1159, 1060, block = 7
        ),
        line("keep counting the birds until the spring comes.", 81, 1077, 640, 1103, block = 7),
        line(
            "Written by Mina Park, Kids Times reporter Words to know: huddle, nesting, researcher",
            586, 1151, 1160, 1165, block = 8
        )
    )

    val penguinsSentences = listOf(
        "Every winter, thousands of emperor penguins walk across the frozen sea to reach their nesting grounds.",
        "Scientists say that more birds arrived this year than last year.",
        "The penguins huddle together to stay warm when the wind blows hard.",
        "Each bird takes a turn standing on the outside of the group, and then it moves back to the warm middle.",
        "Researchers hope the sea ice will stay strong until the chicks are ready to swim.",
        "They will keep counting the birds until the spring comes."
    )

    val robot = listOf(
        line("The Kids Times | Science & Technology | Page 5", 80, 61, 429, 78, block = 0),
        line("A Robot Helps Children Read Books", 81, 130, 1040, 178, block = 1),
        line("A small robot listens to a student reading a picture book. (Photo: City Library)", 81, 582, 607, 597, block = 2),
        line(
            "A city library has a new friend for young readers. The small robot listens carefully while",
            81, 638, 1159, 663, block = 3
        ),
        line("children read stories out loud.", 81, 679, 443, 699, block = 3),
        line(
            "When a child stops at a hard word, the robot gives a gentle hint. Teachers say the",
            80, 743, 1159, 767, block = 4
        ),
        line("students are reading more books every week.", 81, 785, 618, 811, block = 4),
        line("Written by Leo Han, Kids Times reporter", 900, 850, 1161, 864, block = 5)
    )

    val robotSentences = listOf(
        "A city library has a new friend for young readers.",
        "The small robot listens carefully while children read stories out loud.",
        "When a child stops at a hard word, the robot gives a gentle hint.",
        "Teachers say the students are reading more books every week."
    )

    private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int, block: Int) =
        OcrLine(text, left, top, right, bottom, block)
}
