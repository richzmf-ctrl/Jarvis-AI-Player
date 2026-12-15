import json, os
import os
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'content/ages')
def M(stat, n, label): return {"stat": stat, "min": n, "label": label}
def crafted(item, n, label): return M(f"minecraft.crafted:minecraft.{item}", n, label)
def mined(block, n, label): return M(f"minecraft.mined:minecraft.{block}", n, label)
def used(item, n, label): return M(f"minecraft.used:minecraft.{item}", n, label)
def age(id, name, start, end, precision, tech, clothing, currency, styles, transport, food, jobs, milestones, events=(), note=None, region="global", sources=(), labels=None, prev=None):
    d = {"id": id, "name": name, "region": region,
         "dates": {"start": start, "end": end, "precision": precision},
         "tech": tech, "clothing": clothing, "currency": currency,
         "buildingStyles": list(styles), "transport": list(transport), "food": list(food), "occupations": list(jobs),
         "milestones": list(milestones), "events": list(events), "sources": list(sources)}
    if note: d["dates"]["note"] = note
    if labels: d["labels"] = labels
    if prev: d["prev"] = prev
    return d
GEN = ["Encyclopaedia Britannica (general reference)"]

prehistory = {"pack": "history.prehistory", "name": "Prehistoric Ages", "layer": "archaeological", "track": "history",
 "note": "Archaeological period names describe stages of technology, not dates that apply everywhere. Start and end years are approximate and differ by region; they are shown for the regions where the terms are most used (Near East and Europe) and labelled approximate. Not every society passed through every stage.",
 "ages": [
  age("paleolithic", "Paleolithic Age", -300000, -10000, "approximate", 0, "prehistoric", "gift_exchange",
      ["windbreak", "hide_tent", "rock_shelter"], ["walking"], ["foraged_berries", "cooked_meat", "fish"],
      ["forager", "hunter", "toolmaker"],
      [crafted("wooden_pickaxe", 1, "Make the first stone-working tool"), crafted("campfire", 1, "Control fire (build a campfire)")],
      [{"name": "Earliest known Homo sapiens fossils (Jebel Irhoud, Morocco)", "when": "c. 300,000 years ago", "certainty": "archaeological-estimate"},
       {"name": "Cave paintings at Chauvet (France)", "when": "c. 36,000 years ago", "certainty": "archaeological-estimate"}],
      note="Start uses the earliest known Homo sapiens fossils; stone tools are far older.",
      sources=["Smithsonian National Museum of Natural History, Human Origins Program"] + GEN),
  age("mesolithic", "Mesolithic Age", -10000, -6000, "approximate", 1, "prehistoric", "gift_exchange",
      ["round_hut", "fishing_camp"], ["walking", "dugout_canoe"], ["fish", "nuts", "game"],
      ["forager", "fisher", "toolmaker"],
      [crafted("oak_boat", 1, "Build a dugout canoe (boat)"), crafted("fishing_rod", 1, "Fish with a line")],
      [{"name": "Post-glacial forests spread across Europe", "when": "c. 10,000-8,000 BCE", "certainty": "archaeological-estimate"}],
      note="Term used mainly for Europe; the Near East equivalent is often called Epipaleolithic.", region="Europe", sources=GEN),
  age("neolithic", "Neolithic Revolution", -10000, -4500, "approximate", 2, "prehistoric", "barter",
      ["mudbrick_house", "granary", "village"], ["walking", "dugout_canoe"], ["bread", "porridge", "milk"],
      ["farmer", "herder", "potter", "builder"],
      [used("wheat_seeds", 64, "Plant 64 wheat seeds"), crafted("bread", 32, "Bake 32 bread")],
      [{"name": "Farming begins in the Fertile Crescent", "when": "c. 9,500 BCE", "certainty": "archaeological-estimate"},
       {"name": "Çatalhöyük settlement (Anatolia)", "when": "c. 7,100-5,700 BCE", "certainty": "archaeological-estimate"}],
      note="Farming started independently at different times in several regions (Near East, China, Mesoamerica, the Andes, New Guinea, Africa).",
      sources=GEN),
  age("copper_age", "Copper Age (Chalcolithic)", -5000, -3300, "approximate", 3, "prehistoric", "barter",
      ["mudbrick_house", "temple_platform"], ["walking", "dugout_canoe", "pack_animal"], ["bread", "beer", "lentils"],
      ["farmer", "smith", "potter", "trader"],
      [crafted("copper_ingot", 32, "Smelt 32 copper ingots")],
      [{"name": "Ötzi the Iceman carries a copper axe", "when": "c. 3,300 BCE", "certainty": "archaeological-estimate"}], region="Near East and Europe", sources=GEN),
  age("bronze_age", "Bronze Age", -3300, -1200, "approximate", 4, "mesopotamian", "weighed_silver",
      ["city_wall", "palace", "ziggurat"], ["walking", "pack_animal", "ox_cart", "sailing_boat"], ["bread", "beer", "dates", "fish"],
      ["farmer", "smith", "scribe", "merchant", "priest"],
      [crafted("copper_block", 4, "Store bronze-age metal (4 copper blocks)"), crafted("writable_book", 1, "Keep written records")],
      [{"name": "Cuneiform writing in Sumer", "when": "c. 3,200 BCE", "certainty": "archaeological-estimate"},
       {"name": "Late Bronze Age collapse in the eastern Mediterranean", "when": "c. 1,200-1,150 BCE", "certainty": "debated"}],
      note="Dates are for the Near East; the Bronze Age began later in much of Europe and Asia.", region="Near East", sources=GEN),
  age("iron_age", "Iron Age", -1200, -500, "approximate", 5, "biblical", "weighed_silver",
      ["fortified_town", "four_room_house", "temple"], ["walking", "pack_animal", "ox_cart", "chariot", "sailing_boat"], ["bread", "olive_oil", "wine"],
      ["farmer", "blacksmith", "merchant", "scribe", "soldier"],
      [crafted("iron_ingot", 64, "Smelt 64 iron ingots"), crafted("iron_hoe", 2, "Make iron farm tools")],
      [{"name": "Iron working spreads across the eastern Mediterranean", "when": "c. 1,200-1,000 BCE", "certainty": "archaeological-estimate"}],
      note="Near East dates; iron working arrived later in northern Europe and independently developed in parts of Africa.", region="Near East", sources=GEN)
 ]}

civ = {"pack": "history.civilizations", "name": "Five Ancient Civilization Campaigns", "layer": "regional", "note": "Each civilization is its own campaign track that branches from the Neolithic. Periods overlap in real history and here.",
 "ages": [
  age("mesopotamia", "Ancient Mesopotamia", -4000, -539, "approximate", 4, "mesopotamian", "weighed_silver",
      ["ziggurat", "clay_brick_city", "irrigation_canal", "temple"], ["walking", "pack_animal", "ox_cart", "reed_boat"], ["barley_bread", "beer", "dates", "fish"],
      ["farmer", "scribe", "priest", "merchant", "builder", "potter"],
      [crafted("bricks", 256, "Fire 256 bricks for a ziggurat"), used("water_bucket", 16, "Dig irrigation (place water 16 times)"), crafted("writable_book", 1, "Keep written records")],
      [{"name": "Uruk becomes one of the first cities", "when": "c. 4,000-3,100 BCE", "certainty": "archaeological-estimate"},
       {"name": "Code of Hammurabi", "when": "c. 1,754 BCE", "certainty": "documented-approximate"},
       {"name": "Babylon falls to Cyrus of Persia", "when": "539 BCE", "certainty": "documented"}],
      region="Mesopotamia (modern Iraq)", prev=["neolithic"], sources=GEN),
  age("egypt", "Ancient Egypt", -3100, -30, "approximate", 4, "egyptian", "grain_deben",
      ["pyramid", "temple", "mudbrick_village", "obelisk"], ["walking", "reed_boat", "sailing_boat", "pack_animal"], ["bread", "beer", "onions", "fish"],
      ["farmer", "scribe", "priest", "stonemason", "builder", "weaver"],
      [crafted("sandstone", 512, "Cut 512 sandstone for monuments"), crafted("bread", 64, "Store 64 bread from the harvest")],
      [{"name": "Unification of Upper and Lower Egypt", "when": "c. 3,100 BCE", "certainty": "archaeological-estimate"},
       {"name": "Great Pyramid of Giza built", "when": "c. 2,560 BCE", "certainty": "archaeological-estimate"},
       {"name": "Egypt becomes a Roman province", "when": "30 BCE", "certainty": "documented"}],
      region="Nile Valley", prev=["neolithic"], sources=GEN),
  age("ancient_china", "Ancient China", -1600, 220, "approximate", 5, "ancient_chinese", "ban_liang",
      ["palace_complex", "rammed_earth_wall", "courtyard_house", "fortification"], ["walking", "chariot", "ox_cart", "river_boat"], ["millet", "rice", "tea", "noodles"],
      ["farmer", "bronze_caster", "silk_weaver", "scribe", "official", "soldier"],
      [crafted("copper_block", 8, "Cast bronze vessels (8 copper blocks)"), crafted("white_wool", 64, "Produce 64 cloth for silk work"), crafted("stone_bricks", 256, "Raise fortifications")],
      [{"name": "Shang dynasty bronze working and oracle-bone writing", "when": "c. 1,600-1,046 BCE", "certainty": "archaeological-estimate"},
       {"name": "Qin unification and standardised coinage", "when": "221 BCE", "certainty": "documented"},
       {"name": "End of the Han dynasty", "when": "220 CE", "certainty": "documented"}],
      region="Yellow and Yangtze river valleys", prev=["neolithic"], sources=GEN),
  age("ancient_greece", "Ancient Greece", -800, -146, "approximate", 6, "greek", "drachma",
      ["temple", "amphitheater", "agora", "stoa", "harbor"], ["walking", "sailing_boat", "trireme", "ox_cart"], ["bread", "olive_oil", "wine", "cheese", "fish"],
      ["farmer", "potter", "philosopher", "merchant", "sailor", "builder"],
      [crafted("quartz_pillar", 32, "Carve 32 columns"), crafted("oak_boat", 4, "Build a small fleet")],
      [{"name": "First recorded Olympic Games", "when": "776 BCE", "certainty": "traditional-date"},
       {"name": "Parthenon built in Athens", "when": "447-432 BCE", "certainty": "documented"},
       {"name": "Rome sacks Corinth", "when": "146 BCE", "certainty": "documented"}],
      region="Aegean", prev=["iron_age"], sources=GEN),
  age("ancient_rome", "Ancient Rome", -753, 476, "approximate", 7, "roman", "denarius",
      ["forum", "aqueduct", "villa", "amphitheater", "roman_road", "bath_house"], ["walking", "roman_road", "ox_cart", "sailing_boat", "horse"], ["bread", "garum", "olive_oil", "wine"],
      ["farmer", "legionary", "engineer", "merchant", "senator", "builder"],
      [crafted("stone_bricks", 512, "Pave roads (512 stone bricks)"), crafted("smooth_stone", 128, "Build an aqueduct channel")],
      [{"name": "Traditional founding of Rome", "when": "753 BCE", "certainty": "legendary-tradition"},
       {"name": "Denarius introduced", "when": "c. 211 BCE", "certainty": "documented-approximate"},
       {"name": "Deposition of the last Western Roman emperor", "when": "476 CE", "certainty": "documented"}],
      note="753 BCE is the traditional (legendary) founding date.", region="Italy and the Mediterranean", prev=["iron_age"], sources=GEN)
 ]}

medieval = {"pack": "history.medieval", "name": "Medieval Age Campaigns", "layer": "archaeological", "track": "history",
 "note": "European period names. Byzantine, Islamic, African, Asian and American societies of the same centuries are supported as regional content packs (see regionalOverlaps); they are not treated as later or earlier stages.",
 "regionalOverlaps": [
   {"name": "Byzantine Empire", "from": 330, "to": 1453, "certainty": "documented"},
   {"name": "Islamic Golden Age (Abbasid era)", "from": 750, "to": 1258, "certainty": "documented-approximate"},
   {"name": "Mali Empire", "from": 1235, "to": 1600, "certainty": "documented-approximate"},
   {"name": "Song dynasty China", "from": 960, "to": 1279, "certainty": "documented"},
   {"name": "Classic Maya period", "from": 250, "to": 900, "certainty": "archaeological-estimate"}],
 "ages": [
  age("late_antiquity", "Late Antiquity", 284, 600, "approximate", 7, "medieval", "solidus",
      ["basilica", "villa", "walled_town"], ["walking", "horse", "ox_cart", "sailing_boat"], ["bread", "wine", "olive_oil"],
      ["farmer", "monk", "soldier", "merchant", "builder"],
      [crafted("bookshelf", 4, "Found a library (4 bookshelves)")], [{"name": "Constantinople founded as capital", "when": "330 CE", "certainty": "documented"}], sources=GEN, prev=["ancient_rome"]),
  age("early_middle_ages", "Early Middle Ages", 500, 1000, "approximate", 7, "medieval", "penny",
      ["timber_hall", "monastery", "motte_and_bailey"], ["walking", "horse", "ox_cart", "sailing_boat"], ["pottage", "bread", "ale"],
      ["farmer", "monk", "smith", "lord", "weaver"],
      [crafted("stone_bricks", 128, "Build a monastery")], [{"name": "Charlemagne crowned emperor", "when": "800 CE", "certainty": "documented"}], sources=GEN),
  age("viking_age", "Viking Age", 793, 1066, "approximate", 7, "viking", "hacksilver",
      ["longhouse", "harbor", "trading_post"], ["walking", "longship", "horse"], ["fish", "porridge", "mead"],
      ["farmer", "sailor", "shipwright", "trader", "smith"],
      [crafted("oak_boat", 6, "Build longships (6 boats)")], [{"name": "Raid on Lindisfarne", "when": "793 CE", "certainty": "documented"}, {"name": "Battle of Stamford Bridge", "when": "1066 CE", "certainty": "documented"}], region="Scandinavia and North Atlantic", sources=GEN),
  age("high_middle_ages", "High Middle Ages", 1000, 1300, "approximate", 8, "medieval", "penny",
      ["castle", "cathedral", "guild_hall", "market_town", "university"], ["walking", "horse", "cart", "sailing_ship"], ["bread", "ale", "cheese"],
      ["farmer", "mason", "guild_merchant", "knight", "scholar", "tailor"],
      [crafted("stone_bricks", 1024, "Build a castle (1024 stone bricks)"), crafted("bookshelf", 12, "Found a university library")], [{"name": "University of Bologna", "when": "1088 CE", "certainty": "traditional-date"}], sources=GEN),
  age("late_middle_ages", "Late Middle Ages", 1300, 1500, "approximate", 8, "medieval", "penny",
      ["castle", "half_timbered_house", "market_hall"], ["walking", "horse", "cart", "carrack"], ["bread", "ale", "pies"],
      ["farmer", "guild_merchant", "printer", "tailor", "soldier"],
      [crafted("book", 32, "Print 32 books")], [{"name": "Gutenberg's printing press", "when": "c. 1450", "certainty": "documented-approximate"}], sources=GEN)
 ]}

early_modern = {"pack": "history.early_modern", "name": "Ten Historical Ages and the Regency Expansion", "layer": "archaeological", "track": "history",
 "note": "These ages overlap; ranges are conventional European periodisations. Cities carry over between ages: progression unlocks new styles and recipes, it never resets the world.",
 "ages": [
  age("renaissance", "Renaissance", 1400, 1600, "approximate", 9, "renaissance", "florin", ["palazzo", "domed_church", "piazza"], ["walking", "horse", "carriage_early", "carrack"], ["bread", "wine", "pasta"], ["artist", "architect", "banker", "merchant", "tailor"], [crafted("quartz_block", 64, "Build a palazzo in fine stone")], [{"name": "Brunelleschi's dome, Florence", "when": "1420-1436", "certainty": "documented"}], sources=GEN),
  age("age_of_exploration", "Age of Exploration", 1415, 1650, "approximate", 9, "renaissance", "real", ["harbor", "fort", "warehouse"], ["walking", "horse", "galleon"], ["ship_biscuit", "salted_fish"], ["sailor", "navigator", "cartographer", "merchant"], [crafted("compass", 4, "Make navigation instruments"), crafted("map", 8, "Chart 8 maps")], [{"name": "Portuguese capture of Ceuta", "when": "1415", "certainty": "documented"}], note="Includes colonial violence; represented only through educational context.", sources=GEN),
  age("reformation", "Reformation", 1517, 1648, "approximate", 9, "renaissance", "thaler", ["town_church", "printing_house"], ["walking", "horse", "carriage_early"], ["bread", "beer"], ["printer", "preacher", "scholar"], [crafted("book", 64, "Print 64 books")], [{"name": "Luther's Ninety-five Theses", "when": "1517", "certainty": "documented"}, {"name": "Peace of Westphalia", "when": "1648", "certainty": "documented"}], sources=GEN),
  age("baroque", "Baroque Age", 1600, 1750, "approximate", 10, "baroque", "livre", ["palace", "formal_garden", "opera_house"], ["walking", "horse", "carriage"], ["bread", "chocolate", "coffee"], ["musician", "architect", "courtier", "tailor"], [crafted("gold_block", 2, "Gild a palace (2 gold blocks)")], [{"name": "Palace of Versailles expanded", "when": "1661-1710", "certainty": "documented"}], sources=GEN),
  age("scientific_revolution", "Scientific Revolution", 1543, 1687, "approximate", 10, "baroque", "livre", ["observatory", "laboratory"], ["walking", "horse", "carriage"], ["bread", "coffee"], ["scientist", "instrument_maker", "scholar"], [crafted("spyglass", 1, "Build a telescope (spyglass)"), crafted("clock", 1, "Make a clock")], [{"name": "Copernicus, De revolutionibus", "when": "1543", "certainty": "documented"}, {"name": "Newton, Principia", "when": "1687", "certainty": "documented"}], sources=GEN),
  age("enlightenment", "Enlightenment", 1685, 1815, "approximate", 11, "georgian", "lsd", ["townhouse", "coffee_house", "library"], ["walking", "horse", "carriage", "canal_boat"], ["tea", "coffee", "bread"], ["scholar", "printer", "merchant", "banker"], [crafted("bookshelf", 24, "Fill a public library")], [{"name": "Encyclopédie published", "when": "1751-1772", "certainty": "documented"}], sources=GEN),
  age("age_of_revolutions", "Age of Revolutions", 1774, 1849, "approximate", 11, "georgian", "lsd", ["assembly_hall", "townhouse"], ["walking", "horse", "carriage", "canal_boat"], ["bread", "tea"], ["politician", "printer", "soldier", "merchant"], [crafted("writable_book", 8, "Draft a constitution")], [{"name": "American Declaration of Independence", "when": "1776", "certainty": "documented"}, {"name": "French Revolution begins", "when": "1789", "certainty": "documented"}], sources=GEN),
  age("industrial_revolution", "Industrial Revolution", 1760, 1840, "approximate", 12, "georgian", "lsd", ["mill", "factory", "terrace_house", "canal"], ["walking", "horse", "carriage", "canal_boat", "steam_railway"], ["bread", "tea", "potatoes"], ["factory_worker", "engineer", "mechanic", "railway_worker"], [crafted("rail", 256, "Lay 256 rails"), crafted("furnace", 16, "Build 16 furnaces")], [{"name": "Watt's improved steam engine patent", "when": "1769", "certainty": "documented"}, {"name": "Liverpool and Manchester Railway opens", "when": "1830", "certainty": "documented"}], sources=GEN),
  age("regency", "Regency Era (Special Expansion)", 1811, 1820, "documented", 11, "regency", "lsd", ["townhouse", "country_estate", "ballroom", "landscape_garden", "tea_room", "tailor_shop"], ["walking", "horse", "carriage", "sailing_ship"], ["tea", "cake", "roast_dinner", "ices"], ["tailor", "merchant", "banker", "estate_manager", "musician", "household_staff"], [crafted("quartz_block", 128, "Build a townhouse facade"), crafted("cake", 8, "Host a formal dinner (8 cakes)")], [{"name": "Prince of Wales becomes Prince Regent", "when": "1811", "certainty": "documented"}, {"name": "George III dies; Regency ends", "when": "1820", "certainty": "documented"}], note="Extended campaign option: c. 1795-1837.", region="Britain", sources=GEN),
  age("victorian", "Victorian Era", 1837, 1901, "documented", 13, "victorian", "lsd", ["terrace_house", "railway_station", "glasshouse", "museum"], ["walking", "horse", "carriage", "steam_railway", "steamship", "bicycle"], ["tea", "bread", "fish_and_chips"], ["engineer", "factory_worker", "railway_worker", "clerk", "tailor"], [crafted("glass", 512, "Build a glasshouse"), crafted("rail", 512, "Extend the railway")], [{"name": "Queen Victoria's reign", "when": "1837-1901", "certainty": "documented"}, {"name": "Great Exhibition, London", "when": "1851", "certainty": "documented"}], region="Britain", sources=GEN),
  age("second_industrial_revolution", "Second Industrial Revolution", 1870, 1914, "approximate", 14, "edwardian", "lsd", ["steel_frame_building", "power_station", "department_store"], ["walking", "steam_railway", "electric_tram", "bicycle", "early_automobile"], ["bread", "canned_food"], ["engineer", "electrician", "factory_worker", "chemist"], [crafted("redstone_lamp", 16, "Electric light (16 redstone lamps)"), crafted("iron_block", 16, "Produce steel")], [{"name": "Practical incandescent lamp (Edison, Swan)", "when": "1879-1880", "certainty": "documented"}], sources=GEN)
 ]}

def decade(y, clothing, currency, styles, transport, jobs, ms, events, tech, note=None):
    return age(f"d{y}s", f"{y}-{y+9}", y, min(y+9, 2026), "documented", tech, clothing, currency, styles, transport, ["varied"], jobs, ms, events, note=note, sources=GEN)
modern = {"pack": "history.modern", "name": "Modern Decade Campaigns", "layer": "archaeological", "track": "history",
 "note": "One configuration per decade. Content for the 2020s is documented through December 2026; anything later is fictional and labelled so. Technology from a later decade is not available earlier unless alternate-history mode is on.",
 "ages": [
  decade(1900, "edwardian", "national_currency", ["edwardian_house", "department_store"], ["walking", "steam_railway", "electric_tram", "bicycle", "early_automobile"], ["clerk", "factory_worker", "engineer"], [crafted("powered_rail", 32, "Electrify a line")], [{"name": "Wright brothers' first powered flight", "when": "1903", "certainty": "documented"}], 15),
  decade(1910, "d1910s", "national_currency", ["apartment_block", "cinema"], ["walking", "steam_railway", "electric_tram", "early_automobile"], ["factory_worker", "nurse", "mechanic"], [crafted("minecart", 8, "Build a fleet of carts")], [{"name": "First World War", "when": "1914-1918", "certainty": "documented"}], 16, note="War is represented only through educational context."),
  decade(1920, "d1920s", "national_currency", ["art_deco_building", "jazz_club"], ["walking", "automobile", "electric_tram", "subway"], ["clerk", "musician", "mechanic"], [crafted("jukebox", 1, "Open a music hall")], [{"name": "Commercial radio broadcasting begins", "when": "1920", "certainty": "documented"}], 17),
  decade(1930, "d1930s", "national_currency", ["streamline_moderne", "dam"], ["walking", "automobile", "bus", "subway", "early_aircraft"], ["construction_worker", "engineer", "farmer"], [crafted("stone_bricks", 2048, "Build a public works project")], [{"name": "Great Depression", "when": "1929-1939", "certainty": "documented"}], 18),
  decade(1940, "d1940s", "national_currency", ["prefab_house", "airfield"], ["walking", "automobile", "bus", "aircraft"], ["factory_worker", "pilot", "nurse"], [crafted("iron_block", 64, "Industrial production")], [{"name": "Second World War", "when": "1939-1945", "certainty": "documented"}], 19, note="War is represented only through educational context."),
  decade(1950, "d1950s", "national_currency", ["suburban_house", "diner", "motel"], ["walking", "automobile", "bus", "aircraft", "subway"], ["engineer", "teacher", "salesperson"], [crafted("white_concrete", 512, "Build suburbs")], [{"name": "Television becomes common in homes (US/UK)", "when": "1950s", "certainty": "documented"}], 20),
  decade(1960, "d1960s", "national_currency", ["modernist_tower", "university_campus"], ["walking", "automobile", "jet_aircraft", "high_speed_rail"], ["scientist", "engineer", "teacher"], [crafted("observer", 8, "Build automation")], [{"name": "Tokaido Shinkansen opens", "when": "1964", "certainty": "documented"}, {"name": "Apollo 11 Moon landing", "when": "1969", "certainty": "documented"}], 21),
  decade(1970, "d1970s", "decimal_currency", ["brutalist_building", "shopping_mall"], ["walking", "automobile", "jet_aircraft", "high_speed_rail", "subway"], ["engineer", "programmer", "retail_worker"], [crafted("comparator", 16, "Build early computers (comparators)")], [{"name": "UK Decimal Day", "when": "15 February 1971", "certainty": "documented"}], 22),
  decade(1980, "d1980s", "decimal_currency", ["postmodern_building", "arcade"], ["walking", "automobile", "jet_aircraft", "high_speed_rail"], ["programmer", "banker", "retail_worker"], [crafted("redstone_block", 32, "Power a city grid")], [{"name": "Personal computers spread", "when": "1980s", "certainty": "documented"}], 23),
  decade(1990, "d1990s", "decimal_currency", ["glass_office_tower", "multiplex"], ["walking", "automobile", "jet_aircraft", "high_speed_rail"], ["programmer", "designer", "retail_worker"], [crafted("glass", 1024, "Build glass towers")], [{"name": "World Wide Web opened to the public", "when": "1991", "certainty": "documented"}], 24),
  decade(2000, "d2000s", "decimal_currency", ["skyscraper", "big_box_store"], ["walking", "automobile", "jet_aircraft", "high_speed_rail"], ["programmer", "designer", "logistics_worker"], [crafted("daylight_detector", 16, "Install solar panels")], [{"name": "Euro banknotes and coins introduced", "when": "1 January 2002", "certainty": "documented"}], 25),
  decade(2010, "d2010s", "decimal_currency", ["mixed_use_tower", "green_roof_building"], ["walking", "automobile", "electric_vehicle", "jet_aircraft", "high_speed_rail"], ["programmer", "designer", "delivery_worker"], [crafted("copper_bulb", 32, "Efficient lighting")], [{"name": "Smartphones become widespread", "when": "2010s", "certainty": "documented"}], 26),
  decade(2020, "d2020s", "decimal_currency", ["mass_timber_building", "data_center"], ["walking", "electric_vehicle", "jet_aircraft", "high_speed_rail"], ["programmer", "nurse", "technician"], [crafted("copper_bulb", 128, "Electrify a district")], [{"name": "COVID-19 pandemic", "when": "2020-2023", "certainty": "documented"}], 27,
         note="Documented content ends in December 2026. Years after that, and any future decade, are fictional and labelled as such.")
 ]}

B = lambda x: {"scripture": x}
biblical = {"pack": "biblical", "name": "Biblical History and Narrative Campaign", "layer": "biblical", "track": "biblical",
 "note": "This campaign follows the biblical narrative. Every item is labelled: 'scripture' (what the biblical text describes), 'tradition' (later religious tradition), 'archaeology' (material evidence and scholarly dating, which is often debated) and 'gameplay' (additions made for the game). No dates are assigned to events that are undated in the text or uncertain in scholarship. The campaign can be played on its own or alongside a compatible historical world.",
 "ages": [
  age("eden", "Era 1: Garden of Eden", None, None, "undated", 0, "biblical", "gift_exchange", ["garden"], ["walking"], ["fruit"], ["gardener"], [used("bone_meal", 64, "Tend the garden (use bone meal 64 times)")], labels={"scripture": "Genesis 2-3", "dates": "Not assigned: narrative account.", "gameplay": "Garden-building project; no combat."}),
  age("antediluvian", "Era 2: Antediluvian World", None, None, "undated", 1, "biblical", "barter", ["tent", "first_city"], ["walking"], ["bread", "milk"], ["farmer", "herder", "smith", "musician"], [crafted("iron_ingot", 8, "Work metal (Genesis 4:22 mentions bronze and iron working)")], labels={"scripture": "Genesis 4-5", "dates": "Not assigned: narrative account."}),
  age("flood", "Era 3: Noah and the Flood", None, None, "undated", 2, "biblical", "barter", ["ark"], ["walking", "ark"], ["bread"], ["shipwright", "herder"], [crafted("oak_planks", 1500, "Build the ark (1500 planks)")], labels={"scripture": "Genesis 6-9", "dates": "Not assigned: narrative account.", "gameplay": "The ark is a construction project; the game does not flood the server world."}),
  age("babel", "Era 4: Tower of Babel", None, None, "undated", 3, "biblical", "barter", ["brick_tower", "city"], ["walking"], ["bread"], ["builder", "brickmaker"], [crafted("bricks", 512, "Fire bricks (Genesis 11:3 describes baked brick)")], labels={"scripture": "Genesis 11", "archaeology": "Often compared with Mesopotamian ziggurats; no specific site is established.", "dates": "Not assigned."}),
  age("patriarchs", "Era 5: Age of the Patriarchs", None, None, "undated", 4, "biblical", "weighed_silver", ["tent_camp", "well", "altar"], ["walking", "camel", "pack_animal"], ["bread", "milk", "lentil_stew"], ["herder", "merchant"], [used("water_bucket", 8, "Dig wells")], labels={"scripture": "Genesis 12-50", "archaeology": "Scholars debate the historical setting; no consensus date.", "dates": "Not assigned."}),
  age("exodus", "Era 6: Exodus Era", None, None, "undated", 4, "biblical", "weighed_silver", ["tent_camp", "tabernacle"], ["walking", "pack_animal"], ["bread"], ["herder", "craftsperson"], [crafted("gold_ingot", 16, "Craft the tabernacle furnishings")], labels={"scripture": "Exodus - Deuteronomy", "archaeology": "No scholarly consensus on a date or route.", "dates": "Not assigned."}),
  age("promised_land", "Era 7: Promised Land Era", None, None, "undated", 5, "biblical", "weighed_silver", ["hill_village", "four_room_house", "terrace_farm"], ["walking", "pack_animal", "ox_cart"], ["bread", "olive_oil", "wine"], ["farmer", "herder"], [crafted("stone_bricks", 128, "Terrace the hills")], labels={"scripture": "Joshua", "archaeology": "Hill-country settlement of the Iron Age I (c. 1200-1000 BCE) is often discussed; its relation to the narrative is debated.", "dates": "Not assigned to specific events."}),
  age("judges", "Era 8: Age of the Judges", None, None, "undated", 5, "biblical", "weighed_silver", ["hill_village", "threshing_floor"], ["walking", "pack_animal", "ox_cart"], ["bread", "barley"], ["farmer", "judge", "herder"], [crafted("hay_block", 32, "Store the harvest")], labels={"scripture": "Judges, Ruth", "archaeology": "Iron Age I context (c. 1200-1000 BCE) is commonly cited; individual figures are not independently dated.", "dates": "Not assigned to specific events."}),
  age("kings_prophets", "Era 9: Age of Kings and Prophets", -1000, -586, "approximate", 6, "biblical", "shekel_weight", ["palace", "temple", "city_wall", "water_tunnel"], ["walking", "chariot", "ox_cart", "sailing_ship"], ["bread", "olive_oil", "wine"], ["king", "scribe", "prophet", "stonemason", "merchant"], [crafted("stone_bricks", 1024, "Build a temple and city walls")], [{"name": "Siloam Tunnel inscription (Jerusalem)", "when": "c. 700 BCE", "certainty": "archaeological-estimate"}, {"name": "Babylonian destruction of Jerusalem", "when": "587/586 BCE", "certainty": "documented"}], labels={"scripture": "Samuel, Kings, Chronicles, the Prophets", "archaeology": "Iron Age II kingdoms of Israel and Judah are attested; the dates of early reigns are debated."}),
  age("new_testament", "Era 10: New Testament and Apostolic Era", -6, 100, "approximate", 7, "roman", "denarius", ["synagogue", "fishing_village", "roman_town", "house_church"], ["walking", "fishing_boat", "sailing_ship", "roman_road"], ["bread", "fish", "wine"], ["fisher", "carpenter", "tentmaker", "merchant"], [crafted("oak_boat", 2, "Build fishing boats")], [{"name": "Roman destruction of the Second Temple", "when": "70 CE", "certainty": "documented"}], labels={"scripture": "Gospels, Acts, Epistles", "archaeology": "Roman-period Judea and Galilee are well documented; dates for the life of Jesus are scholarly estimates (birth c. 6-4 BCE)."})
 ]}

for name, pack in [("prehistory", prehistory), ("civilizations", civ), ("medieval", medieval), ("early_modern", early_modern), ("modern", modern), ("biblical", biblical)]:
    json.dump(pack, open(f"{OUT}/{name}.json", "w"), indent=1, ensure_ascii=False)
    print(name, len(pack["ages"]))
