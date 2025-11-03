package gca.caps.doc.maven.plugin;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import org.apache.maven.model.Model;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Mojo(name = "generate-doc", aggregator = true)
public class TestDocMojo extends AbstractMojo {

    @Parameter(property = "outputDirectory", defaultValue = "${project.build.directory}/test-docs")
    private File outputDirectory;

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    public void setOutputDirectory(File outputDirectory) {
        this.outputDirectory = outputDirectory;
    }

    @Override
    public void execute() throws MojoExecutionException {
            execute(project.getBasedir(), project.getModel());
    }

    protected void execute(File baseDir, Model model) throws MojoExecutionException {
        try {
            if (model.getModules().isEmpty()) {
                // Projet simple → traiter directement
                processModule(baseDir, outputDirectory, "", TestType.UNIT_TEST);
                processModule(baseDir, outputDirectory, "", TestType.INTEGRATION_TEST);
            } else {
                // Projet multi-modules
                getLog().info("📚 Projet multi-modules détecté (" + model.getModules().size() + " modules)");
                Files.createDirectories(outputDirectory.toPath());

                StringBuilder rootIndex = new StringBuilder("# Test Documentation\n\n");

                for (String moduleName : model.getModules()) {

                    Path modulePath = baseDir.toPath().resolve(moduleName);
                    Path moduleOutput = outputDirectory.toPath().resolve(moduleName);
                    processModule(modulePath.toFile(), moduleOutput.toFile(), moduleName, TestType.UNIT_TEST);
                    processModule(modulePath.toFile(), moduleOutput.toFile(), moduleName, TestType.INTEGRATION_TEST);

                    rootIndex.append("- [")
                            .append(moduleName)
                            .append("](./")
                            .append(moduleName)
                            .append("/index.md)\n");
                }

                Files.writeString(outputDirectory.toPath().resolve("index.md"), rootIndex.toString());
            }

            getLog().info("✅ Documentation complète générée dans : " + outputDirectory);
        } catch (Exception e) {
            throw new MojoExecutionException("Erreur pendant la génération de la documentation globale", e);
        }
    }

    private void processModule(File moduleDir, File moduleOutput, String moduleName, TestType testType) throws Exception {
        Path testSrc = moduleDir.toPath().resolve(testType.getDirectory());
        if (!Files.exists(testSrc)) return;

        getLog().info("🧩 Processing Module : " + moduleName + " for " + testType.name());
        Files.createDirectories(moduleOutput.toPath());

        StringBuilder moduleIndex = new StringBuilder("# " + moduleName + "\n\n");

        Files.walk(testSrc)
                .filter(path -> path.toString().endsWith(testType.getExtension()))
                .forEach(file -> {
                    try {
                        String markdownName = file.getFileName().toString().replace(".java", ".md");
                        Path outputFile = moduleOutput.toPath().resolve(markdownName);

                        StringBuilder md = new StringBuilder();
                        CompilationUnit cu = StaticJavaParser.parse(file);
                        cu.findAll(ClassOrInterfaceDeclaration.class).stream()
                                .filter(c -> !c.isNestedType())
                                .findFirst()
                                .ifPresent(c -> processTestClass(c, md, 1, cu));

                        Files.writeString(outputFile, md.toString());

                        String displayName = cu.findFirst(ClassOrInterfaceDeclaration.class)
                                .flatMap(c -> c.getAnnotationByName("DisplayName"))
                                .flatMap(a -> {
                                    if (a.isSingleMemberAnnotationExpr()) {
                                        return Optional.of(stripQuotes(a.asSingleMemberAnnotationExpr().getMemberValue().toString()));
                                    } else if (a.isNormalAnnotationExpr()) {
                                        return a.asNormalAnnotationExpr().getPairs().stream()
                                                .filter(p -> p.getNameAsString().equals("value"))
                                                .map(p -> stripQuotes(p.getValue().toString()))
                                                .findFirst();
                                    }
                                    return Optional.empty();
                                })
                                .orElse(file.getFileName().toString().replace(".java", ""));

                        moduleIndex.append("- [")
                                .append(displayName)
                                .append("](")
                                .append(markdownName)
                                .append(")\n");

                    } catch (Exception ex) {
                        getLog().warn("⚠️ Impossible de traiter " + file + " : " + ex.getMessage());
                    }
                });

        Files.writeString(moduleOutput.toPath().resolve("index.md"), moduleIndex.toString());
    }

    private void processTestClass(ClassOrInterfaceDeclaration clazz, StringBuilder md, int level, CompilationUnit cu) {
        // Titre ou DisplayName
        String classDisplay = getAnnotationValue(clazz, "DisplayName");
        if (classDisplay == null) {
            classDisplay = clazz.getNameAsString();
        }

        // Niveau Markdown (#, ##, ###...)
        String prefix = "#".repeat(Math.max(1, level));
        md.append(prefix).append(" ").append(classDisplay).append("\n\n");

        // 2️⃣ Parcourir les méthodes de test de cette classe
        for (MethodDeclaration method : clazz.findAll(MethodDeclaration.class, m -> m.getParentNode().isPresent() && m.getParentNode().get() == clazz)) {

            // Test classique ou paramétré
            if (method.isAnnotationPresent("Test") || method.isAnnotationPresent("ParameterizedTest")) {
                String display = getAnnotationValue(method, "DisplayName");
                if (display == null) {
                    display = method.getNameAsString();
                }

                md.append("- ").append(display).append("\n");

                // Gérer les différentes sources de paramètres
                processValueSource(method, md);
                processEnumSource(method, md);
                processCsvSource(method, md);

                processMethodSource(method, cu, md);
            }
        }

        md.append("\n");


        // Parcourir les classes internes annotées @Nested
        for (ClassOrInterfaceDeclaration inner : clazz.findAll(ClassOrInterfaceDeclaration.class, c -> c.getParentNode().isPresent() && c.getParentNode().get() == clazz)) {
            if (inner.isAnnotationPresent("Nested")) {
                processTestClass(inner, md, level + 1, cu);
            }
        }
    }

    private void processMethodSource(MethodDeclaration method, CompilationUnit cu, StringBuilder md) {
        method.getAnnotationByName("MethodSource").ifPresent(annotation -> {
            String methodName = null;

            // Cas le plus courant : @MethodSource("provideArguments")
            if (annotation.isSingleMemberAnnotationExpr()) {
                Expression valueExpr = annotation.asSingleMemberAnnotationExpr().getMemberValue();
                if (valueExpr.isStringLiteralExpr()) {
                    methodName = valueExpr.asStringLiteralExpr().asString();
                }
            }
            // Cas plus rare : @MethodSource({"method1", "method2"})
            else if (annotation.isNormalAnnotationExpr()) {
                Optional<Expression> valuesExpr = annotation.asNormalAnnotationExpr().getPairs().stream()
                        .filter(p -> p.getNameAsString().equals("value"))
                        .map(MemberValuePair::getValue)
                        .findFirst();

                if (valuesExpr.isPresent()) {
                    Expression valueExpr = valuesExpr.get();
                    if (valueExpr.isArrayInitializerExpr()) {
                        // Si plusieurs méthodes sont mentionnées, on peut les traiter toutes
                        for (Expression e : valueExpr.asArrayInitializerExpr().getValues()) {
                            if (e.isStringLiteralExpr()) {
                                String name = e.asStringLiteralExpr().asString();
                                cu.findAll(MethodDeclaration.class).stream()
                                        .filter(m -> m.getNameAsString().equals(name))
                                        .findFirst()
                                        .ifPresent(provider -> processMethodSource(provider, method, md));
                            }
                        }
                        return; // fin du traitement
                    } else if (valueExpr.isStringLiteralExpr()) {
                        methodName = valueExpr.asStringLiteralExpr().asString();
                    }
                }
            }

            // Si un seul nom de méthode est trouvé
            if (methodName != null) {
                String finalMethodName = methodName;
                cu.findAll(MethodDeclaration.class).stream()
                        .filter(m -> m.getNameAsString().equals(finalMethodName))
                        .findFirst()
                        .ifPresent(provider -> processMethodSource(provider, method, md));
            }
        });
    }

    private String getAnnotationValue(NodeWithAnnotations<?> node, String annotationName) {
        return node.getAnnotationByName(annotationName)
                .flatMap(a -> {
                    if (a.isSingleMemberAnnotationExpr()) {
                        return Optional.of(stripQuotes(a.asSingleMemberAnnotationExpr().getMemberValue().toString()));
                    } else if (a.isNormalAnnotationExpr()) {
                        return a.asNormalAnnotationExpr().getPairs().stream()
                                .filter(p -> p.getNameAsString().equals("value"))
                                .map(p -> stripQuotes(p.getValue().toString()))
                                .findFirst();
                    }
                    return Optional.empty();
                })
                .orElse(null);
    }

    private void processCsvSource(MethodDeclaration method, StringBuilder md) {
        // 1️⃣ Récupérer le pattern du nom depuis @ParameterizedTest(name = "...")
        String pattern = method.getAnnotationByName("ParameterizedTest")
                .flatMap(a -> {
                    if (a.isNormalAnnotationExpr()) {
                        return a.asNormalAnnotationExpr().getPairs().stream()
                                .filter(p -> p.getNameAsString().equals("name"))
                                .map(p -> stripQuotes(p.getValue().toString()))
                                .findFirst();
                    }
                    return Optional.empty();
                })
                .orElse("Test with {0}");

        // 2️⃣ Récupérer l’annotation @CsvSource
        method.getAnnotationByName("CsvSource").ifPresent(csvSource -> {
            List<String> csvLines = new ArrayList<>();

            // --- Cas A : @CsvSource({"A,1", "B,2"})  => SingleMemberAnnotationExpr
            if (csvSource.isSingleMemberAnnotationExpr()) {
                Expression valueExpr = csvSource.asSingleMemberAnnotationExpr().getMemberValue();

                if (valueExpr.isArrayInitializerExpr()) {
                    for (Expression element : valueExpr.asArrayInitializerExpr().getValues()) {
                        if (element.isStringLiteralExpr()) {
                            csvLines.add(element.asStringLiteralExpr().asString());
                        } else {
                            csvLines.add(element.toString());
                        }
                    }
                } else if (valueExpr.isStringLiteralExpr()) {
                    csvLines.add(valueExpr.asStringLiteralExpr().asString());
                }
            }

            // --- Cas B : @CsvSource(value = {"A,1", "B,2"})  => NormalAnnotationExpr
            else if (csvSource.isNormalAnnotationExpr()) {
                NormalAnnotationExpr nae = csvSource.asNormalAnnotationExpr();
                nae.getPairs().stream()
                        .filter(p -> p.getNameAsString().equals("value"))
                        .findFirst()
                        .ifPresent(pair -> {
                            Expression valueExpr = pair.getValue();
                            if (valueExpr.isArrayInitializerExpr()) {
                                for (Expression e : valueExpr.asArrayInitializerExpr().getValues()) {
                                    if (e.isStringLiteralExpr()) {
                                        csvLines.add(e.asStringLiteralExpr().asString());
                                    } else {
                                        csvLines.add(e.toString());
                                    }
                                }
                            } else if (valueExpr.isStringLiteralExpr()) {
                                csvLines.add(valueExpr.asStringLiteralExpr().asString());
                            }
                        });
            }

            // --- 3️⃣ Génération du Markdown
            for (String csvLine : csvLines) {
                String[] parts = csvLine.split("\\s*,\\s*");
                String replaced = pattern;
                for (int i = 0; i < parts.length; i++) {
                    replaced = replaced.replace("{" + i + "}", parts[i]);
                }
                md.append("  - ").append(replaced).append("\n");
            }
        });
    }

    private void processValueSource(MethodDeclaration method, StringBuilder md) {
        // Récupérer le pattern du nom dans @ParameterizedTest(name = "...")
        String pattern = method.getAnnotationByName("ParameterizedTest")
                .flatMap(a -> {
                    if (a.isNormalAnnotationExpr()) {
                        return a.asNormalAnnotationExpr().getPairs().stream()
                                .filter(p -> p.getNameAsString().equals("name"))
                                .map(p -> stripQuotes(p.getValue().toString()))
                                .findFirst();
                    }
                    return Optional.empty();
                })
                .orElse("Test with {0}");

        // Récupérer l’annotation @ValueSource
        method.getAnnotationByName("ValueSource").ifPresent(vs -> {
            if (vs.isNormalAnnotationExpr()) {
                vs.asNormalAnnotationExpr().getPairs().forEach(pair -> {
                    Expression valueExpr = pair.getValue();

                    // Cas typique : @ValueSource(strings = {"a", "b"})
                    if (valueExpr.isArrayInitializerExpr()) {
                        for (Expression element : valueExpr.asArrayInitializerExpr().getValues()) {
                            String value;
                            if (element.isStringLiteralExpr()) {
                                value = element.asStringLiteralExpr().asString();
                            } else {
                                value = element.toString();
                            }

                            String replaced = pattern.replace("{0}", value);
                            md.append("  - ").append(replaced).append("\n");
                        }
                    }

                    // Cas : valeur unique @ValueSource(ints = 42)
                    else if (valueExpr.isLiteralExpr()) {
                        String value = valueExpr.toString();
                        String replaced = pattern.replace("{0}", stripQuotes(value));
                        md.append("  - ").append(replaced).append("\n");
                    }
                });
            }
        });
    }

    private void processEnumSource(MethodDeclaration method, StringBuilder md) {
        // 1️⃣ Récupérer le pattern du nom depuis @ParameterizedTest(name = "...")
        String pattern = method.getAnnotationByName("ParameterizedTest")
                .flatMap(a -> {
                    if (a.isNormalAnnotationExpr()) {
                        return a.asNormalAnnotationExpr().getPairs().stream()
                                .filter(p -> p.getNameAsString().equals("name"))
                                .map(p -> stripQuotes(p.getValue().toString()))
                                .findFirst();
                    }
                    return Optional.empty();
                })
                .orElse("Test with {0}");

        // 2️⃣ Récupérer l’annotation @EnumSource (si présente)
        method.getAnnotationByName("EnumSource").ifPresent(enumSource -> {
            List<String> enumNames = new ArrayList<>();
            String enumClassName = null;

            // --- Cas A : @EnumSource(MyEnum.class)
            if (enumSource.isSingleMemberAnnotationExpr()) {
                Expression valueExpr = enumSource.asSingleMemberAnnotationExpr().getMemberValue();

                if (valueExpr.isClassExpr()) {
                    enumClassName = valueExpr.asClassExpr().getType().asString();
                }
            }

            // --- Cas B : @EnumSource(value = MyEnum.class, names = {"ENUM1", "ENUM2"})
            else if (enumSource.isNormalAnnotationExpr()) {
                NormalAnnotationExpr nae = enumSource.asNormalAnnotationExpr();
                for (MemberValuePair pair : nae.getPairs()) {
                    String key = pair.getNameAsString();
                    Expression valueExpr = pair.getValue();

                    // Récupération de la classe de l'enum
                    if (key.equals("value") && valueExpr.isClassExpr()) {
                        enumClassName = valueExpr.asClassExpr().getType().asString();
                    }

                    // Récupération des noms spécifiques : names = {"ENUM1", "ENUM2"}
                    if (key.equals("names") && valueExpr.isArrayInitializerExpr()) {
                        for (Expression e : valueExpr.asArrayInitializerExpr().getValues()) {
                            if (e.isStringLiteralExpr()) {
                                enumNames.add(e.asStringLiteralExpr().asString());
                            } else {
                                enumNames.add(e.toString());
                            }
                        }
                    }
                }
            }

            // --- 3️⃣ Génération du Markdown
            if (!enumNames.isEmpty()) {
                for (String name : enumNames) {
                    String replaced = pattern.replace("{0}", name);
                    md.append("  - ").append(replaced).append("\n");
                }
            } else if (enumClassName != null) {
                // Si aucune liste "names" n’est fournie, on documente juste la classe
                md.append("  - Enum class: ").append(enumClassName).append("\n");
            }
        });
    }

    private void processMethodSource(MethodDeclaration provider, MethodDeclaration testMethod, StringBuilder md) {
        // Récupérer le template du nom dans @ParameterizedTest(name = "...")
        String pattern = testMethod.getAnnotationByName("ParameterizedTest")
                .flatMap(a -> {
                    if (a.isNormalAnnotationExpr()) {
                        return a.asNormalAnnotationExpr().getPairs().stream()
                                .filter(p -> p.getNameAsString().equals("name"))
                                .map(p -> stripQuotes(p.getValue().toString()))
                                .findFirst();
                    }
                    return Optional.empty();
                })
                .orElse("Test with {0}"); // fallback par défaut

        // Trouver tous les appels à arguments(...)
        provider.findAll(MethodCallExpr.class).stream()
                .filter(call -> call.getNameAsString().equals("arguments"))
                .forEach(argumentsCall -> {
                    List<String> argValues = new ArrayList<>();

                    for (Expression argExpr : argumentsCall.getArguments()) {
                        // Cas Named.of("Label", "value")
                        if (argExpr.isMethodCallExpr()) {
                            MethodCallExpr mce = argExpr.asMethodCallExpr();
                            if (mce.getScope().isPresent()
                                    && mce.getScope().get().toString().equals("Named")
                                    && mce.getNameAsString().equals("of")) {
                                // Utiliser le label (arg[0])
                                Expression labelExpr = mce.getArgument(0);
                                if (labelExpr.isStringLiteralExpr()) {
                                    argValues.add(labelExpr.asStringLiteralExpr().asString());
                                } else {
                                    argValues.add(labelExpr.toString());
                                }
                                continue;
                            }
                        }

                        // Cas simple : "value1"
                        if (argExpr.isStringLiteralExpr()) {
                            argValues.add(argExpr.asStringLiteralExpr().asString());
                        } else {
                            argValues.add(argExpr.toString());
                        }
                    }

                    // Remplacement des {n} dans le pattern
                    String replaced = pattern;
                    for (int i = 0; i < argValues.size(); i++) {
                        replaced = replaced.replace("{" + i + "}", argValues.get(i));
                    }

                    md.append("  - ").append(replaced).append("\n");
                });
    }

    private static String stripQuotes(String s) {
        return s.replaceAll("^\"|\"$", "");
    }
}
