import sys, types
sys.modules['psycopg'] = types.ModuleType('psycopg')
sys.path.insert(0, str(__import__("pathlib").Path(__file__).parent))
import station_photos as sp
assert sp.norm("Estação Ferroviária de Aveiro") == "aveiro", sp.norm("Estação Ferroviária de Aveiro")
assert sp.norm("Granja do Ulmeiro - Alfarelos") == "granja ulmeiro alfarelos"
items = [
  {"qid":"Q1","label":"Estação Ferroviária de Aveiro","file":"a.jpg","lat":40.6436,"lon":-8.6400},
  {"qid":"Q2","label":"Apeadeiro de Esgueira","file":"e.jpg","lat":40.6500,"lon":-8.6290},
  {"qid":"Q3","label":"Estação Ferroviária de Coimbra","file":"c.jpg","lat":40.2090,"lon":-8.4330},
  {"qid":"Q4","label":"Estação Ferroviária de Coimbra-B","file":"cb.jpg","lat":40.2230,"lon":-8.4410},
]
st = [("94-1","Aveiro",40.6435,-8.6398),("94-2","Esgueira",40.6502,-8.6300),("94-3","Coimbra-B",40.2226,-8.4415),
      ("94-4","Coimbra",40.2092,-8.4335),("94-5","Longe",41.0,-8.0),("94-6","Sem coords",None,None)]
m = sp.match(st, items)
print({k: v["qid"] for k, v in m.items()})
assert {k: v["qid"] for k, v in m.items()} == {"94-1":"Q1","94-2":"Q2","94-3":"Q4","94-4":"Q3"}
print("ok")

# Filtro das fotos da categoria
assert sp.good_file("Estacao Aveiro 2019.jpg", 4000, 3000, "image/jpeg")
assert not sp.good_file("Mapa da linha.jpg", 4000, 3000, "image/jpeg")
assert not sp.good_file("Vertical.jpg", 2000, 3000, "image/jpeg")
assert not sp.good_file("Pequena.jpg", 800, 600, "image/jpeg")
assert not sp.good_file("Desenho.png", 4000, 3000, "image/png")

# CSV: manual substitui, "-f" exclui, "-" = sem foto, máximo 5
auto = {"A": [("a1.jpg", True), ("a2.jpg", True)], "B": [("b1.jpg", True), ("b2.jpg", True)], "C": [("c1.jpg", True)],
        "D": [(f"d{i}.jpg", True) for i in range(8)]}
rows = [{"codigo": "A", "ficheiro": "File:m1.jpg"}, {"codigo": "A", "ficheiro": "m2.jpg"},
        {"codigo": "B", "ficheiro": "-b1.jpg"}, {"codigo": "C", "ficheiro": "-"}, {"codigo": "E", "ficheiro": "e.jpg"}]
o = sp.apply_overrides(auto, rows)
assert o == {"A": [("m1.jpg", True), ("m2.jpg", True)], "B": [("b2.jpg", True)],
             "D": [(f"d{i}.jpg", True) for i in range(5)], "E": [("e.jpg", True)]}, o
print("ok 2")
