package com.devicebase.domain.usecase

import com.devicebase.domain.model.Device
import com.devicebase.domain.util.fmt

enum class Direction { HIGHER, LOWER, NONE }

enum class UnitSystem { METRIC, IMPERIAL }

const val NO_DATA = "Нет данных"

class SpecContext(val scoring: Scoring, val units: UnitSystem = UnitSystem.METRIC)

/**
 * Одна строка характеристик. Используется и на странице смартфона, и в таблице сравнения.
 * direction показывает, что считается «лучше»: больше, меньше или это не сравнимо (NONE).
 */
data class Spec(
    val label: String,
    val category: Category?,
    val info: String,
    val direction: Direction,
    val numeric: (Device, SpecContext) -> Double?,
    val text: (Device, SpecContext) -> String
)

object Specs {

    private fun mem(list: List<Int>): String =
        if (list.isEmpty()) NO_DATA
        else list.joinToString(" · ") { if (it >= 1024) "${it / 1024} ТБ" else "$it ГБ" }

    private fun len(v: Double?, c: SpecContext): String {
        if (v == null) return NO_DATA
        return if (c.units == UnitSystem.IMPERIAL) "${(v / 25.4).fmt(2)} дюйма" else "${v.fmt(1)} мм"
    }

    private fun watts(v: Double?, zeroLabel: String): String = when {
        v == null -> NO_DATA
        v <= 0.0 -> zeroLabel
        else -> "${v.fmt(1)} Вт"
    }

    val all: List<Spec> = listOf(
        // ---- Общее
        Spec("Год выпуска", null, "Год анонса или начала продаж устройства.", Direction.NONE,
            { d, _ -> d.year.toDouble().takeIf { it > 0 } }, { d, _ -> d.year.takeIf { it > 0 }?.toString() ?: NO_DATA }),
        Spec("Цена при выпуске", null,
            "Стартовая цена в США в долларах, если она известна. Региональные цены отличаются.", Direction.LOWER,
            { d, _ -> d.launchPriceUsd?.toDouble() },
            { d, _ -> d.launchPriceUsd?.let { "\$it" } ?: NO_DATA }),
        Spec("NanoReview: общий балл", null,
            "Независимая оценка NanoReview по шкале от 0 до 100. Не смешивается с рейтингом ČEZAR.", Direction.HIGHER,
            { d, _ -> d.nrScore?.takeIf { it > 0 }?.toDouble() },
            { d, _ -> d.nrScore?.takeIf { it > 0 }?.let { "$it/100" } ?: NO_DATA }),

        // ---- Дисплей
        Spec("Диагональ", Category.DISPLAY,
            "Размер экрана по диагонали в дюймах. Больше — удобнее смотреть видео, меньше — компактнее телефон.",
            Direction.NONE, { d, _ -> d.displayInches.takeIf { it > 0.0 } }, { d, _ -> d.displayInches.takeIf { it > 0.0 }?.let { "${it.fmt(2)}″" } ?: NO_DATA }),
        Spec("Разрешение", Category.DISPLAY,
            "Количество пикселей экрана по вертикали и горизонтали. Чем больше, тем чётче изображение.",
            Direction.NONE, { _, _ -> null }, { d, _ -> d.resolution.takeIf { it != "Нет данных" && it.isNotBlank() }?.replace("x", " × ") ?: NO_DATA }),
        Spec("Плотность пикселей", Category.DISPLAY,
            "Пикселей на дюйм (ppi), рассчитана из разрешения и диагонали. Выше 400 ppi отдельные пиксели почти не видны.",
            Direction.HIGHER, { d, c -> c.scoring.pixelsPerInch(d) },
            { d, c -> c.scoring.pixelsPerInch(d)?.let { "${it.fmt(0)} ppi" } ?: NO_DATA }),
        Spec("Частота обновления", Category.DISPLAY,
            "Сколько раз в секунду обновляется картинка. 120 Гц делает прокрутку и анимации заметно плавнее, чем 60 Гц.",
            Direction.HIGHER, { d, _ -> d.refreshHz?.toDouble() }, { d, _ -> d.refreshHz?.let { "$it Гц" } ?: NO_DATA }),
        Spec("Тип матрицы", Category.DISPLAY,
            "Технология экрана. OLED/AMOLED — глубокий чёрный и контраст; LTPO — переменная частота для экономии заряда; IPS — классическая ЖК-матрица.",
            Direction.NONE, { _, _ -> null }, { d, _ -> d.panel }),
        Spec("Пиковая яркость", Category.DISPLAY,
            "Максимальная яркость по заявлению производителя (обычно в HDR или на солнце). Выше — лучше читается на улице.",
            Direction.HIGHER, { d, _ -> d.peakNits?.toDouble() },
            { d, _ -> d.peakNits?.let { "$it нит" } ?: NO_DATA }),
        Spec("NanoReview: дисплей", Category.DISPLAY, "Оценка экрана NanoReview по шкале от 0 до 100.",
            Direction.HIGHER, { d, _ -> d.nrDisplay?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.nrDisplay?.takeIf { it > 0 }?.let { "$it/100" } ?: NO_DATA }),

        // ---- Производительность
        Spec("Процессор (SoC)", Category.PERFORMANCE,
            "Систем-на-чипе: процессор, графика и модем в одном кристалле. Определяет скорость работы и игры.",
            Direction.NONE, { _, _ -> null }, { d, _ -> d.soc }),
        Spec("Техпроцесс", Category.PERFORMANCE,
            "Размер элементов чипа в нанометрах. Меньше число — обычно выше эффективность и меньше нагрев.",
            Direction.LOWER, { d, c -> c.scoring.soc(d)?.nm?.takeIf { it > 0 }?.toDouble() },
            { d, c -> c.scoring.soc(d)?.nm?.takeIf { it > 0 }?.let { "$it нм" } ?: NO_DATA }),
        Spec("Число ядер CPU", Category.PERFORMANCE,
            "Количество вычислительных ядер процессора. Само по себе не показывает скорость — важна и архитектура.",
            Direction.NONE, { d, c -> c.scoring.soc(d)?.cores?.takeIf { it > 0 }?.toDouble() },
            { d, c -> c.scoring.soc(d)?.cores?.takeIf { it > 0 }?.toString() ?: NO_DATA }),
        Spec("Конфигурация CPU", Category.PERFORMANCE,
            "Из каких ядер состоит процессор: мощные для нагрузки и экономичные для фона.",
            Direction.NONE, { _, _ -> null }, { d, c -> c.scoring.soc(d)?.cpu ?: NO_DATA }),
        Spec("Графика (GPU)", Category.PERFORMANCE,
            "Графический процессор, отвечает за игры и отрисовку интерфейса.",
            Direction.NONE, { _, _ -> null }, { d, c -> c.scoring.soc(d)?.gpu ?: NO_DATA }),
        Spec("Индекс класса SoC", Category.PERFORMANCE,
            "Редакторская оценка класса чипа от 0 до 100. Это НЕ результат бенчмарка, а ориентир для сравнения поколений.",
            Direction.HIGHER, { d, c -> c.scoring.soc(d)?.classIndex?.takeIf { it > 0 }?.toDouble() },
            { d, c -> c.scoring.soc(d)?.classIndex?.takeIf { it > 0 }?.toString() ?: NO_DATA }),
        Spec("Результаты бенчмарков", Category.PERFORMANCE,
            "Дополнительные измерения из источников, если они доступны.", Direction.NONE, { _, _ -> null },
            { d, _ -> if (d.benchmarks.isEmpty()) NO_DATA else d.benchmarks.entries.joinToString("\n") { "${it.key}: ${it.value}" } }),
        Spec("AnTuTu", Category.PERFORMANCE, "Результат теста производительности AnTuTu. Сравнивать корректно только одинаковые версии теста.",
            Direction.HIGHER, { d, _ -> d.antutu?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.antutu?.takeIf { it > 0 }?.toString() ?: NO_DATA }),
        Spec("Geekbench 6 — одно ядро", Category.PERFORMANCE, "Производительность одного ядра CPU в Geekbench 6.",
            Direction.HIGHER, { d, _ -> d.geekbenchSingle?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.geekbenchSingle?.takeIf { it > 0 }?.toString() ?: NO_DATA }),
        Spec("Geekbench 6 — все ядра", Category.PERFORMANCE, "Многопоточная производительность CPU в Geekbench 6.",
            Direction.HIGHER, { d, _ -> d.geekbenchMulti?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.geekbenchMulti?.takeIf { it > 0 }?.toString() ?: NO_DATA }),
        Spec("NanoReview: производительность", Category.PERFORMANCE, "Оценка производительности NanoReview, отдельно от результатов бенчмарков.",
            Direction.HIGHER, { d, _ -> d.nrPerformance?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.nrPerformance?.takeIf { it > 0 }?.let { "$it/100" } ?: NO_DATA }),
        Spec("NanoReview: игры", Category.PERFORMANCE, "Оценка игрового потенциала NanoReview.",
            Direction.HIGHER, { d, _ -> d.nrGaming?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.nrGaming?.takeIf { it > 0 }?.let { "$it/100" } ?: NO_DATA }),

        // ---- Память
        Spec("Оперативная память", Category.MEMORY,
            "RAM — быстрая память для запущенных приложений. Больше RAM — меньше перезагрузок приложений в фоне.",
            Direction.HIGHER, { d, _ -> d.maxRam.toDouble().takeIf { it > 0 } }, { d, _ -> mem(d.ramGb) }),
        Spec("Встроенная память", Category.MEMORY,
            "Объём хранилища для приложений, фото и файлов. Варианты зависят от версии устройства.",
            Direction.HIGHER, { d, _ -> d.maxStorage.toDouble().takeIf { it > 0 } }, { d, _ -> mem(d.storageGb) }),

        // ---- Камеры
        Spec("Основная камера", Category.CAMERA,
            "Разрешение главного модуля в мегапикселях. Количество мегапикселей не определяет качество фото напрямую.",
            Direction.NONE, { d, _ -> d.mainCameraMp?.toDouble() }, { d, _ -> d.mainCameraMp?.let { "$it МП" } ?: NO_DATA }),
        Spec("Набор камер", Category.CAMERA,
            "Все тыловые модули: основной, ультраширокий, телефото и т. д.",
            Direction.NONE, { _, _ -> null },
            { d, _ -> if (d.cameras.isEmpty()) NO_DATA else d.cameras.joinToString("\n") }),
        Spec("NanoReview: камера", Category.CAMERA, "Независимая оценка камеры NanoReview. Не выводится из числа мегапикселей.",
            Direction.HIGHER, { d, _ -> d.nrCamera?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.nrCamera?.takeIf { it > 0 }?.let { "$it/100" } ?: NO_DATA }),

        // ---- Аккумулятор
        Spec("Ёмкость аккумулятора", Category.BATTERY,
            "Ёмкость в мАч. Реальная автономность зависит ещё от экрана и процессора, поэтому сравнивать лучше устройства одного класса.",
            Direction.HIGHER, { d, _ -> d.batteryMah.toDouble().takeIf { it > 0 } }, { d, _ -> d.batteryMah.takeIf { it > 0 }?.let { "$it мАч" } ?: NO_DATA }),
        Spec("NanoReview: автономность", Category.BATTERY, "Оценка автономности NanoReview по шкале от 0 до 100.",
            Direction.HIGHER, { d, _ -> d.nrBattery?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.nrBattery?.takeIf { it > 0 }?.let { "$it/100" } ?: NO_DATA }),

        // ---- Зарядка
        Spec("Проводная зарядка", Category.CHARGING,
            "Максимальная заявленная мощность проводной зарядки. Некоторые производители (например, Apple) её не указывают.",
            Direction.HIGHER, { d, _ -> d.wiredW }, { d, _ -> watts(d.wiredW, "Нет") }),
        Spec("Беспроводная зарядка", Category.CHARGING,
            "Максимальная заявленная мощность зарядки по воздуху (Qi/MagSafe и др.).",
            Direction.HIGHER, { d, _ -> d.wirelessW }, { d, _ -> watts(d.wirelessW, "Нет") }),

        // ---- Корпус
        Spec("Высота", Category.BODY, "Высота корпуса.", Direction.NONE,
            { d, _ -> d.heightMm }, { d, c -> len(d.heightMm, c) }),
        Spec("Ширина", Category.BODY, "Ширина корпуса.", Direction.NONE,
            { d, _ -> d.widthMm }, { d, c -> len(d.widthMm, c) }),
        Spec("Толщина", Category.BODY, "Толщина корпуса. Тоньше — удобнее в кармане.", Direction.LOWER,
            { d, _ -> d.thicknessMm }, { d, c -> len(d.thicknessMm, c) }),
        Spec("Вес", Category.BODY, "Масса устройства. Легче — удобнее держать одной рукой.", Direction.LOWER,
            { d, _ -> d.weightG.toDouble().takeIf { it > 0 } },
            { d, c -> d.weightG.takeIf { it > 0 }?.let { if (c.units == UnitSystem.IMPERIAL) "${(it / 28.3495).fmt(1)} унции" else "$it г" } ?: NO_DATA }),
        Spec("Защита от воды и пыли", Category.BODY,
            "Стандарт IP: первая цифра — пыль, вторая — вода. IP68 выдерживает погружение, IP54 — только брызги.",
            Direction.HIGHER, { d, c -> c.scoring.ipRank(d.ip) }, { d, _ -> d.ip ?: NO_DATA }),
        Spec("Материал рамки", Category.BODY, "Из чего сделана боковая рамка.", Direction.NONE,
            { _, _ -> null }, { d, _ -> d.frame ?: NO_DATA }),
        Spec("Задняя панель", Category.BODY, "Материал задней крышки.", Direction.NONE,
            { _, _ -> null }, { d, _ -> d.back ?: NO_DATA }),

        // ---- Связь
        Spec("5G", Category.CONNECTIVITY, "Поддержка сетей пятого поколения в этой версии устройства.", Direction.HIGHER,
            { d, _ -> d.has5g?.let { if (it) 1.0 else 0.0 } }, { d, _ -> when (d.has5g) { true -> "Да"; false -> "Нет"; null -> NO_DATA } }),
        Spec("Порт USB", Category.CONNECTIVITY,
            "Тип и версия порта. USB 3.x быстрее копирует файлы, чем USB 2.0.", Direction.NONE,
            { _, _ -> null }, { d, _ -> d.usb ?: NO_DATA }),
        Spec("NanoReview: связь", Category.CONNECTIVITY, "Оценка возможностей связи NanoReview.",
            Direction.HIGHER, { d, _ -> d.nrConnectivity?.takeIf { it > 0 }?.toDouble() }, { d, _ -> d.nrConnectivity?.takeIf { it > 0 }?.let { "$it/100" } ?: NO_DATA }),

        // ---- Программное обеспечение
        Spec("ОС при выпуске", Category.SOFTWARE, "Версия и оболочка системы, с которой устройство вышло.", Direction.NONE,
            { _, _ -> null }, { d, _ -> d.os }),
        Spec("Срок обновлений", Category.SOFTWARE,
            "Сколько лет производитель обещает выпускать обновления. У некоторых устройств срок для ОС и для патчей безопасности различается.",
            Direction.HIGHER, { d, _ -> d.updateYears?.toDouble() },
            { d, _ -> d.updateYears?.let { "$it лет" } ?: NO_DATA })
    )

    fun forCategory(c: Category?): List<Spec> = all.filter { it.category == c }
}
